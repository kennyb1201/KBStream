package com.kennyb1201.kbstream.data.mdblist

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.addon.AppContextHolder
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheDao
import com.kennyb1201.kbstream.data.cache.TmdbJsonCacheEntity
import com.kennyb1201.kbstream.data.history.WatchHistoryDatabase
import com.kennyb1201.kbstream.data.library.TasteRatingSubmission
import com.kennyb1201.kbstream.data.library.TasteRatingTracker
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveOutcome
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveResponseRules
import com.kennyb1201.kbstream.data.trackers.TrackerRemoveResult
import com.kennyb1201.kbstream.data.trackers.trackerRemoveHttpFailure
import com.kennyb1201.kbstream.data.namedEpisodeNumber
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.publiclists.PublicListCard
import com.kennyb1201.kbstream.data.publiclists.PublicListDirectory
import com.kennyb1201.kbstream.data.publiclists.PublicListRules
import com.kennyb1201.kbstream.data.publiclists.PublicListSaveOutcome
import com.kennyb1201.kbstream.data.publiclists.PublicListTitle
import com.kennyb1201.kbstream.data.publiclists.PublicListVendor
import com.kennyb1201.kbstream.data.publiclists.PublicListsAnswer
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.kennyb1201.kbstream.data.settings.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.prefs.Prefs

/**
 * `progress` for POST /scrobble/{start,pause,stop}, as the whole percentage
 * MDBList validates: a fractional value is rejected with HTTP 400
 * ("progress: Ensure that there are no more than 5 digits in total."), and
 * the player hands in a computed position/length ratio scaled to 0-100, so
 * its raw Double (6.184509511134195) failed every live scrobble — nothing
 * ever showed up as now-playing while the separate /sync/watched writes kept
 * working. Clamped so a position past the reported end can never overflow.
 */
internal fun mdblistScrobbleProgress(progress: Double): Int =
    if (progress.isNaN()) 0 else progress.roundToInt().coerceIn(0, 100)

/**
 * One entry of a media response's `ratings` array: `{source, value, score}`.
 *
 * `value` is the provider's own number (IMDb/TMDB/MAL are out of 10,
 * Letterboxd is stars, RT/Metacritic are out of 100) while `score` is
 * MDBList's normalized 0-100 figure — the API documentation calls it the
 * "best field to use consistently", so it is preferred and the native value
 * is only a fallback for older/partial payloads.
 */
data class MdbListRatingEntry(
    val source: String,
    val value: Double? = null,
    val score: Double? = null,
    val votes: Int? = null
)

/**
 * Native scale of each source's `value`, used only when `score` is absent so
 * a fallback is never an order of magnitude off (an IMDb 8.8 must not render
 * as "9%", nor a TMDB 81 as "81.0").
 */
private val MDBLIST_NATIVE_MAX: Map<String, Double> = mapOf(
    "imdb" to 10.0,
    "tmdb" to 10.0,
    "trakt" to 10.0,
    "mal" to 10.0,
    "myanimelist" to 10.0,
    "letterboxd" to 5.0,
    "tomatoes" to 100.0,
    "metacritic" to 100.0,
    "rogerebert" to 100.0,
    "audience" to 100.0
)

/**
 * Canonical 0-100 figure for one rating entry, or null when the source sent
 * nothing usable. A zero is treated as "no rating": MDBList omits absent
 * sources rather than zeroing them, and "0.0" / "0%" on a chip is noise.
 */
internal fun mdbListPercentOf(entry: MdbListRatingEntry): Double? {
    entry.score
        ?.takeIf { it.isFinite() && it > 0.0 }
        ?.let { return it.coerceAtMost(100.0) }

    val native = entry.value?.takeIf { it.isFinite() && it > 0.0 } ?: return null
    val nativeMax = MDBLIST_NATIVE_MAX[entry.source.lowercase()] ?: 100.0
    // Some payloads already hand back a normalized number for a source whose
    // native scale is smaller: a value that cannot fit the native range is
    // read as a percentage instead of being scaled a second time.
    if (nativeMax >= 100.0 || native > nativeMax * 2.0) return native.coerceAtMost(100.0)
    return (native / nativeMax * 100.0).coerceAtMost(100.0)
}

private fun formatOutOfTen(percent: Double?): String? = percent
    ?.let { String.format(AppLanguage.currentDisplayLocale(), "%.1f", it / 10.0) }

private fun formatPercent(percent: Double?): String? =
    percent?.let { "${it.roundToInt()}%" }

private fun formatMetacritic(percent: Double?): String? =
    percent?.let { "${it.roundToInt()}/100" }

/**
 * Maps a media response's `ratings` array onto the display model.
 *
 * IMDb/TMDB/MyAnimeList read as x/10 (their own convention), Rotten
 * Tomatoes/Trakt/Letterboxd as percent, Metacritic as x/100. Returns null
 * when no source produced a usable figure, which is the UI's signal to omit
 * the row entirely.
 */
internal fun buildMdbListRatings(entries: List<MdbListRatingEntry>): MdbListRatings? {
    if (entries.isEmpty()) return null

    // First entry per source wins: a payload that repeats a source (critics
    // and audience both under "tomatoes") must not flip the chip value
    // between refreshes.
    val bySource = LinkedHashMap<String, MdbListRatingEntry>(entries.size)
    entries.forEach { entry ->
        val key = entry.source.lowercase()
        if (!bySource.containsKey(key)) bySource[key] = entry
    }

    fun percentOf(vararg sources: String): Double? {
        sources.forEach { source ->
            bySource[source]?.let { entry ->
                mdbListPercentOf(entry)?.let { return it }
            }
        }
        return null
    }

    fun votesOf(vararg sources: String): Int? {
        sources.forEach { source ->
            bySource[source]?.votes?.takeIf { it >= 0 }?.let { return it }
        }
        return null
    }

    val votes = buildMap {
        votesOf("imdb")?.let { put("IMDb", it) }
        votesOf("tomatoes", "rotten_tomatoes")?.let { put("Rotten Tomatoes", it) }
        votesOf("tmdb")?.let { put("TMDB", it) }
        votesOf("metacritic")?.let { put("Metacritic", it) }
        votesOf("trakt")?.let { put("Trakt", it) }
        votesOf("letterboxd")?.let { put("Letterboxd", it) }
        votesOf("mal", "myanimelist")?.let { put("MyAnimeList", it) }
    }

    val ratings = MdbListRatings(
        imdb = formatOutOfTen(percentOf("imdb")),
        tmdb = formatOutOfTen(percentOf("tmdb")),
        rottenTomatoes = formatPercent(percentOf("tomatoes", "rotten_tomatoes")),
        metacritic = formatMetacritic(percentOf("metacritic")),
        trakt = formatPercent(percentOf("trakt")),
        letterboxd = formatPercent(percentOf("letterboxd")),
        myAnimeList = formatOutOfTen(percentOf("mal", "myanimelist")),
        votes = votes.takeIf { it.isNotEmpty() }
    )
    return ratings.takeIf { it.hasAny }
}

/**
 * One entry inside an MDBList list or watchlist (GET /lists/{id}/items,
 * GET /watchlist/items). Only the fields the Library tab needs.
 */
data class MdbListEntry(
    val title: String?,
    val mediaType: String,
    val year: Int?,
    val poster: String?,
    val imdbId: String?,
    val tmdbId: Int?
)

/**
 * One user list on the account (GET /lists/user).
 */
data class MdbListUserList(
    val id: Int,
    val name: String,
    val itemCount: Int
)

/**
 * Critic/audience ratings pulled from MDBList for one title. All fields are
 * preformatted display strings so the UI can render them verbatim
 * ("8.1", "95%", "78/100").
 *
 * Replaces the old OMDb row with the same shape but adds more sources
 * (Trakt / Letterboxd / MyAnimeList) that OMDb did not carry. Fails soft:
 * any network/parse problem or a blank key yields null so the detail screen
 * simply omits the ratings row.
 */
@JsonClass(generateAdapter = true)
data class MdbListRatings(
    val imdb: String? = null,
    val tmdb: String? = null,
    val rottenTomatoes: String? = null,
    val metacritic: String? = null,
    val trakt: String? = null,
    val letterboxd: String? = null,
    val myAnimeList: String? = null,
    // G4: per-source vote counts when the payload carried them (nullable so
    // Moshi keeps the legacy JSON byte-identical when absent).
    val votes: Map<String, Int>? = null,
    // G4/A5: the moment the figures were fetched, so a 7-day disk figure can
    // paint its age instead of pretending to be live.
    val fetchedAtMs: Long? = null
) {
    val hasAny: Boolean
        get() = imdb != null || tmdb != null || rottenTomatoes != null ||
            metacritic != null || trakt != null || letterboxd != null ||
            myAnimeList != null
}

/**
 * One paused MDBList playback session (GET /sync/playback), shaped for the
 * Continue Watching rail merge.
 */
@JsonClass(generateAdapter = true)
data class MdbListPlaybackItem(
    val sessionId: Int,
    val progress: Double,
    val isMovie: Boolean,
    val imdbId: String?,
    val tmdbId: Int?,
    val title: String?,
    val updatedAtMs: Long,
    val runtimeMinutes: Int,
    val season: Int? = null,
    val episode: Int? = null
)

/**
 * Watched-history snapshot for the badge layer, parsed from GET
 * /sync/watched. Keys use the app's id forms so membership checks are
 * direct: movies/shows are "tt123" / "tmdb:456"; episodes are
 * "tt123:S:E" / "tmdb:456:S:E" (show-anchored, so per-episode lookups
 * key off the show's id).
 *
 * Show-level entries only prove PROGRESS (MDBList's watched history has
 * no per-show watched/total counts), so shows land in [startedShowKeys],
 * never in a "completed" set. Episode keys carry the real per-episode
 * watch state.
 */
@JsonClass(generateAdapter = true)
data class MdbListWatchedSnapshot(
    val movieKeys: Set<String> = emptySet(),
    val startedShowKeys: Set<String> = emptySet(),
    val episodeKeys: Set<String> = emptySet(),
    /**
     * imdb ↔ tmdb pairing per show, keyed by the "tmdb:<n>" form.
     *
     * The two id sets above keep both forms of a show on purpose, and by
     * themselves they cannot say which `tt…` goes with which `tmdb:…` - the
     * pairing exists only in the `ids` object the download parsed, and
     * [addKey] split it into two unrelated entries. Recorded here because the
     * Upcoming rail has to collapse a show's two forms BEFORE its cap counts
     * them (spec 2026-11-29); a snapshot with an empty map is the old
     * per-key behaviour, never an error (old disk rows parse this way).
     *
     * Keyed by the `tmdb:` form and pointing at the `tt` form, because the
     * `tt` id is the identity the rest of the app already speaks (local
     * parents, Trakt's preference, the merge's).
     */
    val showIdAliases: Map<String, String> = emptyMap()
) {
    val isEmpty: Boolean
        get() = movieKeys.isEmpty() && startedShowKeys.isEmpty() &&
            episodeKeys.isEmpty()
}

/**
 * Minimal MDBList client (plain OkHttp + org.json, matching the OMDb helper
 * pattern it replaces). API docs: https://api.mdblist.com/docs/ — ratings via
 * GET /{imdb|tmdb}/{movie|show}/{id} and live tracking via the Scrobble
 * (POST /scrobble/start|pause|stop|clear) and Sync (GET /sync/playback,
 * GET/POST /sync/watched[/remove]) sections. The key travels as the `apikey`
 * query parameter on every request.
 */
object MdbListClient {

    // ------------------------------------------------------------------
    // Daily request budget
    //
    // A free MDBList key allows 1,000 requests per day (docs.mdblist.com →
    // API limits; paid tiers start at 10k). The app could spend that on its own
    // refetchable reads: /sync/watched downloads the whole history page by
    // page, and every scrobble event used to invalidate it, so one playback
    // re-downloaded the history repeatedly. When the day is gone the API
    // answers 429 for EVERYTHING — the scrobbles that actually matter
    // included — so requests are now spent in priority order: history writes
    // always go, refetchable reads stop at [READ_BUDGET] and wait for the
    // UTC-day reset. A 429 also stops the calls outright until the allowance
    // is really back, instead of the retry storm the field log showed
    // (scrobble/start 429ing every few seconds).
    // ------------------------------------------------------------------
    /** How long a public directory stays fresh (other people's lists change slowly). */
    private const val PUBLIC_LISTS_TTL_MS = 30 * 60 * 1000L

    /**
     * How long a pinned list's items stay fresh - the directories' own window.
     *
     * A separate name because it answers a different question: a directory page
     * the viewer browsed, versus a list they pinned to Home and that Home
     * re-read on every entry. A list's items change only when someone writes to
     * it, and those writes invalidate the entry outright (see [addToList]), so
     * the window only covers a change made on ANOTHER device - the same
     * staleness the directories already accept.
     */
    private const val LIST_ITEMS_TTL_MS = 30 * 60 * 1000L

    /** One directory page; MDBList's own page size is what this spends on one read. */
    private const val PUBLIC_LIST_LIMIT = 100

    private const val REQUEST_PREFS = "mdblist_request_budget"
    private const val KEY_REQUEST_DAY = "day"

    /** No profile resolved (a request before one is active). */
    private const val DEVICE_SCOPE = "device"

    /**
     * Requests between publishes of this device's spend.
     *
     * 25, not 50 (F1, 2026-12-13): the figure a sibling adds is this device's
     * own count, so the worst case a household can overspend is one device's
     * 25 requests plus the sync lag - the bound the spec states. 50 doubled it
     * for a saving of one enqueue per 25 requests.
     */
    private const val BUDGET_PUBLISH_EVERY = 25

    /** Per-device spend records, one string per profile (see [MdbListSpendLedger]). */
    private const val KEY_DEVICE_LEDGER = "devices"

    /** Sibling devices' published spend, per profile. */
    private const val KEY_SHARED_DAY = "shared_day"
    private const val KEY_SHARED_COUNT = "shared_count"

    /** This device's own aggregate for the active profile. */
    private const val KEY_PROFILE_DAY = "profile_day"
    private const val KEY_PROFILE_COUNT = "profile_count"
    private const val KEY_REQUEST_COUNT = "count"
    private const val KEY_PARK_UNTIL = "park_until"

    /**
     * Refetchable reads stop here, keeping the rest of the day for writes.
     *
     * Declared beside the diagnostics line that prints it (see
     * [mdbListBudgetLine] for both ceilings), so a report of "reads stop 850"
     * cannot describe a limit the interceptor does not apply.
     */
    private const val READ_BUDGET = MDBLIST_READ_BUDGET

    /** Writes stop here — short of the API's own limit, so a 429 is never
     * what stops us. */
    private const val TOTAL_CEILING = MDBLIST_TOTAL_CEILING

    /**
     * Requests per persisted spend count (m28). The counter used to be written
     * to prefs on every request; a daily ceiling tolerates losing the last few
     * counts to a process kill far better than it tolerates an apply() per call.
     */
    private const val BUDGET_PERSIST_EVERY = 5

    /**
     * Tags a request that must go out (a write) rather than a refetch.
     *
     * `internal` for the ratings leg (MdbListRatingWrites.kt): a rating write is
     * a state change like any other, so it must trip the same budget branch and
     * the same 429 park as the writes in this file. Widened, not duplicated -
     * a second tag would exempt a second set of requests from the budget.
     */
    internal val WRITE_TAG = Any()

    /**
     * One API key's spend and backoff.
     *
     * Per KEY, not per process: MDBList keys are per-profile, each with its own
     * ~1k/day allowance, so one shared counter plus one shared 429 backoff let
     * profile A's spend stop profile B's reads even though B's key still had
     * quota - and a 429 on A's key blocked B too. Keyed by a hash of the key, so
     * the secret is never a map entry or a prefs name.
     */
    private class KeyBudget {
        @Volatile var day: String = ""

        /**
         * The EFFECTIVE spend the gate compares: this device's own count plus
         * every sibling's published one (F1, 2026-12-13).
         */
        val count = java.util.concurrent.atomic.AtomicInteger(0)

        /**
         * This device's OWN requests today, the figure that gets published.
         *
         * Kept apart from [count] because the two are no longer the same
         * number: [count] carries the household's total, and publishing that
         * would have every sibling add it again. Storing the effective count as
         * "own" is exactly how the 14:34 paste's `own=465 shared=455` could
         * never become the ~920 the key had really spent.
         */
        val own = java.util.concurrent.atomic.AtomicInteger(0)

        @Volatile var limitedUntilMs: Long = 0L
    }

    private val budgets = java.util.concurrent.ConcurrentHashMap<String, KeyBudget>()

    /**
     * The record for the request's own key, scoped to the ACTIVE PROFILE.
     *
     * The ledger used to be keyed by the key hash alone (spec audit 2026-11-18,
     * Data M5). That is the same thing as "per profile" only while every profile
     * has its own key: two profiles sharing a household key shared one counter
     * AND one budget, and - the bigger half - the whole ledger lived in this
     * device's prefs, so the same profile's allowance counted from zero on every
     * other device. The budget belongs to the profile (its key, its allowance),
     * so the bucket and its persisted keys are now prefixed with the profile id,
     * and the profile blob carries the count so the devices share it (see
     * [spendForActiveProfile] / [applySharedSpend]).
     */
    private fun budgetFor(request: Request): Pair<String, KeyBudget> =
        budgetBucket(keyTag(request.url.queryParameter("apikey").orEmpty()))

    /**
     * The ONE ledger lookup, and why it has to be one.
     *
     * F0 (2026-12-13): the interceptor counted into `profileId|keyHash` while
     * `isLocalBudgetSpent` and `localBudgetLine` read the bare `keyHash` - a
     * bucket nothing ever counted into. So every paste read `budget=0/1000`,
     * which is an EMPTY bucket and not an exhausted key, and the two readers
     * that gate a write and describe the day answered from it. `localPauseMs`
     * had already learned this lesson and said so in its own comment; the other
     * two never did.
     *
     * Every reader now goes through this function, so a fifth reader cannot
     * pick a different tag: the bucket is derived in one place from the request
     * key AND the active profile.
     */
    private fun budgetBucket(keyTagValue: String): Pair<String, KeyBudget> {
        val tag = profileScopedTag(keyTagValue)
        return tag to budgets.getOrPut(tag) { KeyBudget() }
    }

    /** `profile|keyHash`, so one profile's spend can never be another's. */
    private fun profileScopedTag(keyTag: String): String =
        MdbListBudgetTag.tag(activeProfileId(), keyTag)

    private fun profileOfTag(tag: String): String = MdbListBudgetTag.profileOf(tag)

    private fun activeProfileId(): String? = runCatching {
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?.let { com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(it) }
    }.getOrNull()

    private fun budgetPrefs(context: Context) =
        Prefs.file(context, REQUEST_PREFS)

    /**
     * The spend the gate uses for [profileId] on [today]: own + siblings.
     *
     * F1 (2026-12-13). The 14:34 paste read `budget=468 own=465 shared=455` on a
     * key two devices had each spent ~465 of: the effective figure was a MAX, so
     * the second device's spend was invisible and the key earned a real 429 the
     * local ceilings were supposed to prevent. A device's published count is now
     * added to its own, once per device.
     *
     * A record from a build that carried only the single figure is a FLOOR, not
     * a sibling: its number was already "the most any device knew", so adding it
     * to own would count this device's own spend twice.
     */
    private fun effectiveSpend(
        context: Context,
        profileId: String,
        today: String,
        own: Int
    ): Int {
        val prefs = budgetPrefs(context)
        val ledger = prefs.getString(deviceLedgerKey(profileId), null)
        if (!ledger.isNullOrBlank()) {
            val siblings = MdbListSpendLedger.siblingsTotal(ledger, today, deviceTag(context))
            return own + siblings
        }
        if (prefs.getString(sharedDayKey(profileId), "") != today) return own
        return maxOf(own, prefs.getInt(sharedCountKey(profileId), 0).coerceAtLeast(0))
    }

    /** What the OTHER devices spent on [today]: the number the line prints. */
    private fun siblingSpend(context: Context, profileId: String, today: String): Int {
        val ledger = budgetPrefs(context).getString(deviceLedgerKey(profileId), null)
        return MdbListSpendLedger.siblingsTotal(ledger, today, deviceTag(context))
    }

    /**
     * This install's own id, so its published count is never added to itself.
     *
     * A device id of `device` (nothing resolved yet) is safe: it is the value a
     * read before the first write uses, and the merge keeps the real id once it
     * is read.
     */
    private fun deviceTag(context: Context): String =
        runCatching {
            com.kennyb1201.kbstream.data.backup.setup.SetupTransfer.deviceId(context)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: DEVICE_SCOPE

    private fun deviceLedgerKey(profileId: String) = "$KEY_DEVICE_LEDGER:$profileId"

    private fun sharedDayKey(profileId: String) = "$KEY_SHARED_DAY:$profileId"
    private fun sharedCountKey(profileId: String) = "$KEY_SHARED_COUNT:$profileId"

    /**
     * Takes a sibling device's spend for [profileId] when it is today's and
     * higher than what this device has recorded.
     *
     * MAX, for the same reason the kids counter uses MAX: spend only grows
     * inside a UTC day, and an overwrite would let a device that has spent less
     * hand the household its allowance back.
     */
    internal fun applySharedSpend(context: Context, profileId: String, day: String, count: Int) {
        if (profileId.isBlank() || day.isBlank() || count <= 0) return
        if (day != utcDay(System.currentTimeMillis())) return
        val prefs = budgetPrefs(context)
        val known = if (prefs.getString(sharedDayKey(profileId), "") == day) {
            prefs.getInt(sharedCountKey(profileId), 0)
        } else 0
        if (count <= known) return
        prefs.edit()
            .putString(sharedDayKey(profileId), day)
            .putInt(sharedCountKey(profileId), count)
            .apply()
        // If that profile is the one running, its live bucket picks it up now
        // rather than at the next rollover. Only HIS buckets: a sibling's figure
        // is not evidence about any other profile's spend.
        budgets.entries.forEach { (tag, budget) ->
            if (profileOfTag(tag) != profileId) return@forEach
            synchronized(budget) {
                if (budget.day == day && budget.count.get() < count) budget.count.set(count)
            }
        }
    }

    /**
     * What this device has spent today for the ACTIVE profile, for the profile
     * blob (Data M5). Null when nothing has been spent here today.
     */
    internal fun spendForActiveProfile(context: Context): Pair<String, Int>? {
        val profileId = activeProfileId() ?: return null
        return runCatching {
            val prefs = budgetPrefs(context)
            val day = prefs.getString(profileDayKey(profileId), "")?.takeIf { it.isNotBlank() }
                ?: return null
            // OWN only: the two numbers this blob carries are this device's own
            // count and the per-device ledger, so the receiving side can add
            // devices instead of taking the largest one (F1, 2026-12-13).
            val own = prefs.getInt(profileCountKey(profileId), 0)
            if (own <= 0) return null
            day to own
        }.getOrNull()
    }

    private fun profileDayKey(profileId: String) = "$KEY_PROFILE_DAY:$profileId"
    private fun profileCountKey(profileId: String) = "$KEY_PROFILE_COUNT:$profileId"

    /**
     * The per-device spend record this device publishes (F1, 2026-12-13).
     *
     * Built here, not at push time, for the same reason [publishSpend] carries
     * the profiles blob: the number has to be in the document the outbox already
     * holds. Null when this device has spent nothing today, because an empty
     * record would publish a device that spent zero.
     */
    internal fun spendDevicesForActiveProfile(context: Context): String? {
        val profileId = activeProfileId() ?: return null
        return runCatching {
            val prefs = budgetPrefs(context)
            val day = prefs.getString(profileDayKey(profileId), "")?.takeIf { it.isNotBlank() }
                ?: return null
            val own = prefs.getInt(profileCountKey(profileId), 0)
            val merged = MdbListSpendLedger.merge(
                prefs.getString(deviceLedgerKey(profileId), null),
                deviceTag(context),
                day,
                own
            )
            prefs.edit().putString(deviceLedgerKey(profileId), merged).apply()
            merged.takeIf { record -> MdbListSpendLedger.parse(record).isNotEmpty() }
        }.getOrNull()
    }

    /**
     * A pulled per-device record, merged and applied (F1, 2026-12-13).
     *
     * [raw] arrives with the profiles blob. MAX is applied per DEVICE (one
     * device's count only grows inside a day), never across devices: across
     * devices the counts add, which is the whole fix. The live bucket of the
     * profile this device is running picks the sum up at once.
     */
    internal fun applySharedSpendDevices(
        context: Context,
        profileId: String,
        raw: String
    ) {
        if (profileId.isBlank() || raw.isBlank()) return
        // The day rides in every entry (`device|day|count`), so a record whose
        // day field was dropped with the legacy blob is still applicable - and
        // yesterday's entries are discarded by the merge, not by this guard.
        val day = utcDay(System.currentTimeMillis())
        val prefs = budgetPrefs(context)
        val merged = MdbListSpendLedger.mergeAll(
            prefs.getString(deviceLedgerKey(profileId), null),
            MdbListSpendLedger.parse(raw),
            day
        )
        prefs.edit().putString(deviceLedgerKey(profileId), merged).apply()
        val own = if (prefs.getString(profileDayKey(profileId), "") == day) {
            prefs.getInt(profileCountKey(profileId), 0)
        } else {
            0
        }
        val effective = own + MdbListSpendLedger.siblingsTotal(merged, day, deviceTag(context))
        budgets.entries.forEach { (tag, budget) ->
            if (profileOfTag(tag) != profileId) return@forEach
            synchronized(budget) {
                // Never lowered: spend only grows inside a day, and a record that
                // lost an entry must not hand the household its quota back.
                if (budget.day == day && budget.count.get() < effective) {
                    budget.count.set(effective)
                }
            }
        }
    }

    /**
     * Sends this profile's spend with the account's next push (Data M5).
     *
     * The blob is built fresh here rather than at push time because the number
     * has to be in the document the outbox already holds - the same reason the
     * profiles blob is enqueued whole when a profile is edited. No-op when the
     * account is not signed in ([SupabaseSync.enqueuePrefs] returns), so a
     * local-only install pays nothing.
     */
    private fun publishSpend(context: Context) {
        runCatching {
            com.kennyb1201.kbstream.data.sync.SupabaseSync.enqueuePrefs(
                context,
                com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder.KEY_PROFILES,
                com.kennyb1201.kbstream.data.sync.ProfileManager.profilesSyncBlob(context)
            )
        }
    }

    private fun budgetDayKey(tag: String) = "$KEY_REQUEST_DAY:$tag"
    private fun budgetCountKey(tag: String) = "$KEY_REQUEST_COUNT:$tag"
    private fun parkUntilKey(tag: String) = "$KEY_PARK_UNTIL:$tag"

    private fun utcDay(nowMs: Long): String =
        java.time.Instant.ofEpochMilli(nowMs)
            .atOffset(java.time.ZoneOffset.UTC)
            .toLocalDate()
            .toString()

    private fun nextUtcMidnight(nowMs: Long): Long =
        java.time.Instant.ofEpochMilli(nowMs)
            .atOffset(java.time.ZoneOffset.UTC)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(java.time.ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

    /** Rolls THIS key's persisted counter over when the UTC day changes. */
    private fun ensureBudget(budget: KeyBudget, tag: String) = synchronized(budget) {
        val now = System.currentTimeMillis()
        val today = utcDay(now)
        if (budget.day == today) return@synchronized
        val context = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
        val stored = if (context != null) {
            val prefs = budgetPrefs(context)
            if (prefs.getString(budgetDayKey(tag), "") == today) {
                prefs.getInt(budgetCountKey(tag), 0)
            } else 0
        } else 0
        // Start from this device's own count PLUS what the others published for
        // this profile (F1, 2026-12-13 - it was the higher of the two until
        // then): the allowance is the profile's, so two devices at 465 of 1,000
        // have spent 930, not 465. A row from an older build carries one figure
        // and is still read as a floor, see [effectiveSpend].
        val effective = if (context != null) {
            effectiveSpend(context, profileOfTag(tag), today, stored)
        } else {
            stored
        }
        budget.day = today
        budget.own.set(stored)
        budget.count.set(effective)
        if (context != null && budget.limitedUntilMs <= 0L) {
            budget.limitedUntilMs = budgetPrefs(context).getLong(parkUntilKey(tag), 0L)
        }
        // A new UTC day is a new allowance: yesterday's reset no longer
        // applies.
        if (budget.limitedUntilMs < now) budget.limitedUntilMs = 0L
    }

    private fun maySpend(budget: KeyBudget, tag: String, essential: Boolean): Boolean {
        ensureBudget(budget, tag)
        if (budget.limitedUntilMs > System.currentTimeMillis()) return false
        return budget.count.get() < (if (essential) TOTAL_CEILING else READ_BUDGET)
    }

    private fun countRequest(budget: KeyBudget, tag: String) {
        // m28: the check-then-set is one critical section. The interceptor runs
        // on OkHttp threads, and two of them racing a UTC-day rollover could
        // both pass the day check, one increment and persist, and the other
        // then reset the in-memory count to the stale persisted value -
        // under-counting spend, so the device overshot the 850/980 ceilings and
        // earned a real 429 instead of a clean local refusal. `ensureBudget`
        // takes the same monitor (re-entrant), so the reset and the increment
        // cannot interleave.
        synchronized(budget) {
            ensureBudget(budget, tag)
            // Both counters move by one: this request is this device's, and it is
            // also one more against the household's effective spend.
            val own = budget.own.incrementAndGet()
            budget.count.incrementAndGet()
            // Persisted every few requests rather than on every one: an
            // apply() per MDBList call was write amplification on the main
            // thread's own disk, and the counter is a daily ceiling that
            // tolerates losing the last few counts to a process kill.
            if (own <= BUDGET_PERSIST_EVERY || own % BUDGET_PERSIST_EVERY == 0) {
                val context = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
                context?.let {
                    val profileId = profileOfTag(tag)
                    budgetPrefs(it).edit()
                        .putString(budgetDayKey(tag), budget.day)
                        .putInt(budgetCountKey(tag), own)
                        // OWN, never the effective count (F1, 2026-12-13): the
                        // blob's figure is what a sibling ADDS to its own, so
                        // publishing the household total would count it twice.
                        .putString(profileDayKey(profileId), budget.day)
                        .putInt(profileCountKey(profileId), own)
                        .apply()
                    // And publish it, so the household's other devices stop
                    // spending the same allowance blind (Data M5). Every 25
                    // requests of THIS device's own spend: the bound the spec
                    // states for how far a sibling can be behind.
                    if (own > 0 && own % BUDGET_PUBLISH_EVERY == 0) {
                        publishSpend(it)
                    }
                }
            }
        }
    }

    /** 429 → stop calling THIS key until the allowance actually returns. */
    private fun noteRateLimited(budget: KeyBudget, response: Response, tag: String? = null) {
        val body = runCatching { response.peekBody(200).string() }.getOrDefault("")
        val daily = body.contains("Daily API limit", ignoreCase = true)
        val now = System.currentTimeMillis()
        // A non-daily 429 asks for a pause of its OWN length (delta-seconds),
        // and the fixed minute ignored it: too short for a server that asked
        // for five, and a hot loop for one that asked for zero. The floor
        // stays a minute and the ceiling a day, so neither extreme can turn
        // the backoff into a retry storm or a week-long silence.
        val retryAfterSeconds = response.header("Retry-After")?.trim()?.toLongOrNull()
        val until = when {
            daily -> nextUtcMidnight(now)
            retryAfterSeconds != null ->
                now + (retryAfterSeconds * 1_000L).coerceIn(60_000L, 24 * 60 * 60 * 1_000L)
            else -> now + 60_000L
        }
        if (until <= budget.limitedUntilMs) return
        budget.limitedUntilMs = until
        tag?.let { key ->
            com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext?.let { ctx ->
                budgetPrefs(ctx).edit().putLong(parkUntilKey(key), until).apply()
            }
        }
        // F1 (2026-12-13): a 429 is the moment a sibling most needs the figure -
        // it is about to spend the allowance this device just lost.
        com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext
            ?.let { context -> publishSpend(context) }
        Log.w(
            TAG,
            "MDBList rate limited (HTTP ${response.code}" +
                (if (daily) ", daily limit exceeded" else "") +
                ") — pausing MDBList calls for ${(until - now) / 1000}s"
        )
        // A pending scrobble/start retry would only spend more of a budget
        // that is already gone.
        cancelStartRetry()
    }

    private val budgetInterceptor = Interceptor { chain ->
        val request = chain.request()
        val essential = request.tag() === WRITE_TAG
        // Scoped to the request's own key: the budget and the backoff belong to
        // the account the call is billed to, not to the process.
        val (budgetTag, budget) = budgetFor(request)
        if (maySpend(budget, budgetTag, essential)) {
            val response = chain.proceed(request)
            // Counted AFTER the call: a request that never reached MDBList (an
            // IOException, a DNS failure) must not burn the daily budget, which
            // the old count-before-proceed did (see LS-P2-19). A thrown error
            // propagates and is handled by the caller exactly as before.
            countRequest(budget, budgetTag)
            if (response.code == 429) noteRateLimited(budget, response, budgetTag)
            response
        } else {
            val limited = budget.limitedUntilMs > System.currentTimeMillis()
            Log.i(
                TAG,
                "skipped ${request.url.encodedPath} — MDBList daily budget " +
                    "(${budget.count.get()} sent" +
                    (if (limited) ", rate limited" else "") +
                    ")"
            )
            // Callers already fail soft on any non-2xx, and the status says
            // plainly that the budget, not the API, was the limit. The code
            // and message are the constants the watched-snapshot back-off
            // matches on (see MdbListBudgetBlock.kt), so the two ends cannot
            // drift apart: a real 429 must keep reading as transient.
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(MDBLIST_LOCAL_BUDGET_CODE)
                .message(MDBLIST_LOCAL_BUDGET_MESSAGE)
                .body("".toResponseBody(null))
                .build()
        }
    }

    // `internal` for the ratings leg (MdbListRatingWrites.kt), which posts
    // through THIS client on purpose: its budget interceptor is that leg's guard.
    internal val client = BaseHttpClient.derived {
        // 6 s ceiling and the local budget interceptor stay this client's
        // own; the sockets and threads behind it are the process-wide ones.
        callTimeout(6, TimeUnit.SECONDS)
        addInterceptor(budgetInterceptor)
    }

    internal const val BASE = "https://api.mdblist.com"
    private const val TAG = "MDBLIST"


    // ── Watched-snapshot cache ────────────────────────────────────────
    // /sync/watched downloads the ENTIRE watch history (paginated). Detail
    // loads used to hit it inline on every series open, adding seconds of
    // latency the moment an API key was configured. The snapshot is now
    // cached in-process for a short TTL; scrobble/mark actions invalidate
    // it so badges never go stale within a session.
    // Was 5 minutes. The snapshot is a paginated download of the whole watch
    // history and the app re-read it on every detail/home load, so a shorter
    // TTL spends the free key's 1,000 requests/day on re-fetching data that
    // has not changed. A mark/unmark still invalidates it outright.
    //
    // Was 20 minutes. On 2026-10-11 the free key hit 1,002 of its 1,000/day
    // and 429'd with "Daily API limit" while this app's own counter read 762:
    // the budget interceptor can only see THIS process's calls, and the same
    // key is shared with other clients (scripts, other boxes) whose requests
    // are invisible here. The app cannot cap the key, so it is the one that
    // has to poll less. An hour of staleness is the cost, and it is the same
    // shape the 6-hour disk TTL already accepts on cold start: watched badges
    // and the caught-up rail can lag reality by up to [SNAPSHOT_TTL_MS].
    private const val SNAPSHOT_TTL_MS = 60 * 60 * 1000L
    @Volatile private var cachedSnapshot: MdbListWatchedSnapshot? = null

    /**
     * Bumped by [invalidateWatchedSnapshot]. Counts invalidations rather than
     * holding a lock, so a NON-suspend invalidate can still race the suspending
     * fetch: a fetch that started before a mark/unmark must not write its
     * pre-mark blob back (LS-P2-14).
     */
    @Volatile private var snapshotGeneration = 0
    @Volatile private var cachedSnapshotAt = 0L

    /**
     * Cached GET /sync/playback — asked for on every detail-screen open.
     *
     * Was 5 minutes, stretched to 15 for the same volume reason as
     * [SNAPSHOT_TTL_MS]: this read backs the paused-session resume points, so
     * a pause made on another device can now take a quarter of an hour to
     * appear here. That buys up to 8 fewer fetches per hour of app-open time.
     */
    private const val PLAYBACK_TTL_MS = 15 * 60 * 1000L
    @Volatile private var cachedPlayback: List<MdbListPlaybackItem>? = null
    @Volatile private var cachedPlaybackAt = 0L

    /*
     * The API key that produced [cachedPlayback] — the SAME trap
     * [cachedSnapshotKey] closes for the watched snapshot, but here for the
     * paused sessions that become Continue Watching cards. This object is
     * process-wide while the key is PROFILE-scoped (scoped prefs), so without
     * the stamp a profile switch inside the 15-minute TTL served the incoming
     * profile the profile it just left's /sync/playback list: its kids'
     * paused episodes appeared on the other profile's Continue Watching rail
     * until the process restarted or the TTL happened to expire.
     */
    @Volatile private var cachedPlaybackKey = ""

    /*
     * The API key that produced [cachedSnapshot]. This object is
     * process-wide while the key is PROFILE-scoped (scoped prefs), so the
     * cache used to outlive a profile switch and answer the incoming
     * profile with the previous profile's ENTIRE watch history: its
     * started-shows set paints eye badges on the new profile's series and
     * its movies paint checkmarks, with both profiles' Simkl and MDBList
     * histories clean, because the data never came from either account.
     * Stamping the key makes that impossible — a different key always
     * refetches instead of being served from someone else's snapshot.
     */
    @Volatile private var cachedSnapshotKey = ""

    /*
     * When the local budget interceptor last turned the watched-snapshot
     * download away, and WHICH key it happened to.
     *
     * The interceptor answers a spent budget with its own 429, so the failure
     * is permanent for the rest of the day while the download path read it as
     * transient and cached nothing - every later caller missed the cache and
     * tried again, which is the retry storm the field log showed (~40
     * attempts in 30 s). This stamp is what the next calls back off on.
     *
     * Per KEY, like the rest of the cache state: the allowance belongs to the
     * account the call is billed to, so one profile's spent day must not hold
     * another profile's key off.
     */
    @Volatile private var budgetBlockedAt = 0L
    @Volatile private var budgetBlockedKey = ""

    /** True when the last watched snapshot was a stale fallback (F1/F2). */
    @Volatile internal var lastWatchedSnapshotStale: Boolean = false

    /**
     * Per-title audience ratings, keyed "<apiKey>|<mediaType>|<id>".
     *
     * [fetchRatings] was completely uncached: every Detail open spent one of
     * the free key's 1,000/day requests, and ratings move on the order of
     * days. Cached in memory like the watched snapshot and playback list; the
     * key is part of the cache key so a profile switch never serves the
     * previous profile's key's data.
     */
    private const val RATINGS_TTL_MS = 12 * 60 * 60 * 1000L
    private const val RATINGS_CACHE_MAX = 512
    private val ratingsCache =
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MdbListRatings>>()

    // ── Disk cache ────────────────────────────────────────────────────
    // The three reads above were memory-only, so every cold start
    // re-downloaded them and spent the free key's 1,000/day budget on data
    // that has not changed. Persisted in the shared JSON cache table under
    // ACCOUNT-scoped keys (the apiKey is part of every key), so a profile
    // switch can never serve the other profile's blob. A unit test with no
    // app context simply gets no disk cache.
    private const val SNAPSHOT_DISK_TTL_MS = 6 * 60 * 60 * 1000L
    private const val PLAYBACK_DISK_TTL_MS = 30 * 60 * 1000L

    /**
     * How long an EMPTY paused-session answer is trusted, in memory and on
     * disk.
     *
     * Short on purpose: it exists to stop the common "nothing paused" case
     * costing a request on every Detail open, not to hide a pause that was
     * just made on another device.
     */
    private const val PLAYBACK_EMPTY_TTL_MS = 5 * 60 * 1000L
    private const val RATINGS_DISK_TTL_MS = 7 * 24 * 60 * 60 * 1000L

    private val diskMoshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }
    private val ratingsJsonAdapter: JsonAdapter<MdbListRatings> by lazy {
        diskMoshi.adapter(MdbListRatings::class.java)
    }
    private val snapshotJsonAdapter: JsonAdapter<MdbListWatchedSnapshot> by lazy {
        diskMoshi.adapter(MdbListWatchedSnapshot::class.java)
    }
    private val playbackJsonAdapter: JsonAdapter<List<MdbListPlaybackItem>> by lazy {
        diskMoshi.adapter(
            Types.newParameterizedType(List::class.java, MdbListPlaybackItem::class.java)
        )
    }
    private val jsonCacheDao: TmdbJsonCacheDao?
        get() = AppContextHolder.appContext?.let { ctx ->
            runCatching { WatchHistoryDatabase.getInstance(ctx).tmdbJsonCacheDao() }
                .getOrNull()
        }

    /**
     * A stable, non-reversible tag for an MDBList API key: 12 hex characters of
     * its SHA-256. Used for the per-key budget entries AND the disk cache keys,
     * so the raw secret never lands in a prefs name, an in-memory map or a disk
     * row - the same rule Simkl's cache keys already follow.
     */
    internal fun keyTag(apiKey: String): String =
        runCatching {
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(apiKey.toByteArray())
                .take(6)
                .joinToString("") { byte -> "%02x".format(byte) }
        }.getOrElse {
            // A JVM without SHA-256 is not a real one; degrade to a stable
            // per-key value rather than failing a cache lookup.
            apiKey.hashCode().toString(16)
        }

    private fun snapshotDiskKey(apiKey: String) = "mdblist:snapshot:${keyTag(apiKey)}"
    private fun playbackDiskKey(apiKey: String) = "mdblist:playback:${keyTag(apiKey)}"
    private fun ratingsDiskKey(apiKey: String, mediaType: String, id: String) =
        "mdblist:ratings:${keyTag(apiKey)}:${mediaType.lowercase()}:$id"

    private val snapshotMutex = kotlinx.coroutines.sync.Mutex()

    /** Guards the read-modify-write of one snapshot delta (see applySnapshotWrite). */
    private val snapshotWriteLock = Any()

    /** Reads the user-pasted (or build-injected) key, or "" when unset. */    fun apiKey(context: Context): String =
        AppPreferences.getMdbListApiKey(context)

    /** True when scrobbling/sync calls should be attempted. */
    fun isConfigured(context: Context): Boolean =
        apiKey(context).isNotBlank()

    /** Honest key posture for Settings/diagnostics; never exposes a value. */
    internal fun keyMode(context: Context): KeyMode {
        if (AppPreferences.hasPastedMdbListApiKey(context)) return KeyMode.USER
        return if (AppPreferences.isMdbListBuiltInActive(context)) KeyMode.BUILT_IN else KeyMode.NONE
    }

    enum class KeyMode { USER, BUILT_IN, NONE }

    /** Fixed masked placeholder for the shared built-in key; no reveal path. */
    const val BUILT_IN_MASK = "******** (shared built-in key)"

    fun disconnect(context: Context) {
        val accountKey = keyTag(apiKey(context))
        AppPreferences.disconnectMdbList(context)
        runCatching { MdbListCompletionQueue.dropForAccount(context, accountKey) }
        runCatching { TasteRatingSubmission.onTrackerDisconnected(context, TasteRatingTracker.MDBLIST) }
    }

    /**
     * Stores a pasted key, and tells the ratings queue the leg is open again.
     *
     * Every settings surface writes the key through this one function (spec
     * audit 2026-11-18, Data M1). The queue closes a leg whose key was refused
     * and re-opens it when the grant changes, but nothing asked it to try again
     * at that moment: a replacement key left the pending ratings waiting for the
     * next app launch or Home load. MDBList has no connect flow, so "paste a new
     * key" IS its reconnect, and it belongs here beside the write rather than at
     * each of the field's four save paths.
     */
    fun saveApiKey(context: Context, key: String) {
        val accountKey = keyTag(apiKey(context))
        AppPreferences.setMdbListApiKey(context, key)
        if (key.isBlank()) {
            runCatching { MdbListCompletionQueue.dropForAccount(context, accountKey) }
            runCatching {
                TasteRatingSubmission.onTrackerDisconnected(context, TasteRatingTracker.MDBLIST)
            }
            return
        }
        TasteRatingSubmission.onTrackerConnected(context, TasteRatingTracker.MDBLIST)
    }

    /**
     * How long this profile's key is PARKED for, in ms, or 0 when it may spend
     * now (spec audit 2026-11-18, Data L2).
     *
     * The park itself lives in the budget interceptor and was private to it, so
     * the ratings leg could not tell a 429-PARKED key from a healthy one: it
     * answered PAUSED and nothing downstream could say how long for, which left
     * the queue looking frozen. Reading it here is what lets the drain record the
     * park (and wait it out) instead of guessing.
     *
     * A blank key is not parked - there is nothing to wait for.
     */
    fun localPauseMs(context: Context): Long {
        val key = apiKey(context)
        if (key.isBlank()) return 0L
        // Same scoping the ledger itself uses, or this would always miss.
        val budget = budgetBucket(keyTag(key)).second
        return (budget.limitedUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /**
     * Whether this key's daily allowance is spent, asked BEFORE a write.
     *
     * The interceptor's own rule, read from the same per-key record (and the
     * persisted counter behind it), so a surface can report the spent allowance
     * - "no attempt, and diagnostics names the budget" (spec F4) - instead of
     * issuing a request the budget will refuse.
     */
    fun isLocalBudgetSpent(context: Context): Boolean {
        val key = apiKey(context)
        if (key.isBlank()) return false
        val (tag, budget) = budgetBucket(keyTag(key))
        ensureBudget(budget, tag)
        if (budget.limitedUntilMs > System.currentTimeMillis()) return true
        return budget.count.get() >= TOTAL_CEILING
    }

    /**
     * Connection check for the Settings panel: GET /user answers the
     * account's username with a valid key and 403 "Invalid API key"
     * otherwise. Returns the username, or null when the key is rejected
     * (or the network fails — the error string distinguishes).
     */
        /** Distinct verify outcomes: local budget refusal is not a server 429. */
    enum class VerifyState(
        val account: String?,
        val message: String?
    ) {
        VERIFIED(null, null),
        NO_KEY(null, "No key pasted yet"),
        SHARED_BUILT_IN(null, "Shared built-in key (not your account)"),
        BUDGET_REFUSED(null, "Local MDBList budget spent (not a server 429)"),
        SERVER_RATE_LIMITED(null, "MDBList server rate limit (HTTP 429)"),
        REJECTED(null, "Key rejected — check it on mdblist.com/settings"),
        HTTP_ERROR(null, "MDBList error"),
        NETWORK_ERROR(null, "Network error reaching mdblist.com")
    }

    suspend fun verifyKeyState(context: Context): Pair<VerifyState, String?> {
        val key = apiKey(context)
        if (key.isBlank()) return VerifyState.NO_KEY to null
        if (keyMode(context) == KeyMode.BUILT_IN) return VerifyState.SHARED_BUILT_IN to null
        if (isLocalBudgetSpent(context)) return VerifyState.BUDGET_REFUSED to null
        return withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(
                    Request.Builder()
                        .url("$BASE/user?apikey=$key")
                        .get()
                        .tag(WRITE_TAG)
                        .build()
                ).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val root = JSONObject(response.body?.string().orEmpty())
                            val name = root.optString("username", "")
                                .ifBlank { root.optString("name", "MDBList account") }
                            VerifyState.VERIFIED to name
                        }
                        response.code == 401 || response.code == 403 ->
                            VerifyState.REJECTED to null
                        response.code == 429 ->
                            VerifyState.SERVER_RATE_LIMITED to null
                        else -> VerifyState.HTTP_ERROR to "HTTP ${response.code}"
                    }
                }
            }.getOrElse { e ->
                VerifyState.NETWORK_ERROR to (e.message ?: "Network error reaching mdblist.com")
            }
        }
    }

    suspend fun verifyKey(context: Context): Pair<String?, String?> {
        val (state, detail) = verifyKeyState(context)
        return when (state) {
            VerifyState.VERIFIED -> detail to null
            VerifyState.HTTP_ERROR -> null to "MDBList error $detail"
            else -> null to state.message
        }
    }

    /**
     * A numeric field that MDBList may send as a number OR as a string
     * ("8.8"), and may send as ""/"N/A". Anything unusable is null rather
     * than a NaN that would later format as "NaN".
     */
    private fun JSONObject.numberOrNull(name: String): Double? {
        val raw = opt(name) ?: return null
        val parsed = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        }
        return parsed?.takeIf { it.isFinite() }
    }

    /**
     * The media route is `/{provider}/{type}/{id}` — the ratings arrive in
     * that response's `ratings` array, NOT on a `/ratings` sub-path.
     *
     * That sub-path is what this used to call
     * (`/movie/tt0111161/ratings`), which matches no route in the API
     * (the path shape is `/{media_provider}/{media_type}/{media_id}`), so
     * every request 404'd and the detail screen silently showed no ratings
     * for any title. The provider is chosen from the id's shape: IMDb ids
     * go through `imdb`, numeric ids through `tmdb`.
     */
    private fun mediaUrl(mediaId: String, mediaType: String, apiKey: String): String {
        val type = if (mediaType.lowercase() == "movie") "movie" else "show"
        val provider = if (mediaId.startsWith("tt")) "imdb" else "tmdb"
        return "$BASE/$provider/$type/$mediaId?apikey=$apiKey"
    }

    /**
     * MDBList ratings for a movie (type="movie") or a show (type="show").
     * Accepts an IMDb id ("tt0111161") or a numeric TMDB id.
     */
    suspend fun fetchRatings(
        mediaId: String,
        mediaType: String,
        apiKey: String
    ): MdbListRatings? = withContext(Dispatchers.IO) {
        val id = mediaId.trim()
        if (apiKey.isBlank() || id.isBlank()) return@withContext null
        if (!id.startsWith("tt") && id.toIntOrNull() == null) return@withContext null

        val cacheKey = "${keyTag(apiKey)}|${mediaType.lowercase()}|$id"
        val now = System.currentTimeMillis()
        ratingsCache[cacheKey]?.let { (cachedAt, cached) ->
            if (now - cachedAt < RATINGS_TTL_MS) return@withContext cached
        }
        val diskKey = ratingsDiskKey(apiKey, mediaType, id)
        jsonCacheDao?.getByKey(diskKey)?.let { row ->
            if (now - row.updatedAt < RATINGS_DISK_TTL_MS) {
                runCatching { ratingsJsonAdapter.fromJson(row.json) }.getOrNull()
                    ?.takeIf { it.hasAny }
                    ?.let { cached ->
                        val aged = cached.copy(fetchedAtMs = row.updatedAt)
                        ratingsCache[cacheKey] = now to aged
                        return@withContext aged
                    }
            }
        }

        runCatchingCancellable {
            val url = mediaUrl(id, mediaType, apiKey)
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    // Never silent: a routing/auth failure here is exactly what
                    // "the ratings row never shows up" looks like from outside.
                    Log.w(
                        TAG,
                        "ratings HTTP ${response.code} for $id (${mediaType.lowercase()})"
                    )
                    return@use null
                }
                val root = JSONObject(response.body?.string().orEmpty())
                val arr = root.optJSONArray("ratings")
                val entries = ArrayList<MdbListRatingEntry>(arr?.length() ?: 0)
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val node = arr.optJSONObject(i) ?: continue
                        val source = node.optString("source", "").trim()
                        if (source.isBlank()) continue
                        entries += MdbListRatingEntry(
                            source = source,
                            value = node.numberOrNull("value"),
                            score = node.numberOrNull("score"),
                            votes = if (node.has("votes")) {
                                node.optInt("votes", -1).takeIf { it >= 0 }
                            } else {
                                null
                            }
                        )
                    }
                }
                val ratings = buildMdbListRatings(entries)
                if (ratings == null) {
                    Log.i(
                        TAG,
                        "ratings response had no usable sources for $id " +
                            "(entries=${entries.size})"
                    )
                }
                ratings
            }
        }.getOrNull()?.copy(fetchedAtMs = now).also { fetched ->
            // Only real answers are remembered. null is a failed or empty
            // lookup and must keep being retried, not pin "no ratings" for
            // the session.
            if (fetched != null && fetched.hasAny) {
                if (ratingsCache.size > RATINGS_CACHE_MAX) ratingsCache.clear()
                ratingsCache[cacheKey] = now to fetched
                runCatchingCancellable {
                    jsonCacheDao?.upsert(
                        TmdbJsonCacheEntity(
                            key = diskKey,
                            json = ratingsJsonAdapter.toJson(fetched),
                            updatedAt = now
                        )
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Live scrobbling (Scrobble section) — mirrors the Simkl scrobble path
    // in NativePlayerActivity so one playback updates both trackers.
    //
    // POST /scrobble/start  — begin (or un-pause) a session; replaces any
    //                         existing session for the same movie/episode.
    // POST /scrobble/pause  — save progress; >= 80% marks watched.
    // POST /scrobble/stop   — end; >= 80% marks watched, below saves a
    //                         paused session (Continue Watching).
    // POST /scrobble/clear  — delete a paused session (Remove from rail).
    //
    // ── Losing the start to the player's own cancellation ────────────
    // The player mirrors scrobbles from the Simkl job, and every later
    // player event cancels that job. Simkl's call is the FIRST await in it
    // and the MDBList call is the second, so MDBList is the one that can be
    // canceled before its request is ever sent — and playback start is
    // exactly when the events fire fastest (a stream that buffers toggles
    // playing -> buffering -> playing, and each toggle cancels the one
    // before it). A dropped `start` means no session on the dashboard for
    // the entire playback, which is half of the "live scrobbling never
    // shows up" report even before the payload was wrong.
    //
    // So a start that did not get through is retried from the client's OWN
    // scope, which the player cannot cancel. Bounded to a few attempts and
    // canceled the moment the session ends, so a title that genuinely
    // cannot be scrobbled costs two extra requests at most.
    //
    // Deliberately NOT a periodic refresh: /scrobble/start *replaces* the
    // session, so re-sending it with a progress we can only hold stale by
    // would restart the session's clock against a frozen position. A
    // Trakt-style session is extrapolated server-side from the item's
    // runtime, so one accurate start per playback is the correct shape.

    private val START_RETRY_DELAYS_MS =
        longArrayOf(10_000L, 30_000L)

    private val sessionScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sessionMutex = Mutex()

    /**
     * Serializes the scrobble POSTs themselves. A canceled action can wake
     * up (see [postScrobble]) while the action that canceled it is already
     * on the wire, and interleaving the two lets the OLDER state reach the
     * server last — a late "start" landing after the "stop" that ended
     * playback re-opens a session nobody ever closes.
     */
    private val scrobbleSendMutex = Mutex()

    /**
     * The pending start-retry job.
     *
     * Atomic rather than a @Volatile field, because the two writers do not
     * share a lock: [scheduleStartRetry] installs under [sessionMutex], while
     * [cancelStartRetry] is called from non-suspending playback paths and cannot
     * take it. As a plain field, a cancel could read job B, a scheduler then
     * replaced B with C, and the cancel resumed to write `null` over C - a live
     * retry with no reference left to cancel it, free to post "start" after the
     * session has stopped or been replaced. getAndSet makes each swap atomic, so
     * a job is either referenced or cancelled, never orphaned.
     */
    private val startRetryJob = java.util.concurrent.atomic.AtomicReference<Job?>(null)

    /** What a scrobble session points at (movie, or one show episode). */
    private data class ScrobbleTarget(
        val isMovie: Boolean,
        val imdbId: String?,
        val tmdbId: Int?,
        val season: Int?,
        val episode: Int?
    )

    /**
     * Re-posts [action] = "start" after a failure, on a scope the player
     * cannot cancel. Stops as soon as one attempt succeeds, or when the
     * session ends ([cancelStartRetry]) / the key is gone.
     *
     * Both the key and the profile it belongs to are CAPTURED HERE, not
     * re-read at retry time. The retry outlives the player's job by design, so
     * a profile switch in the meantime used to make it post this session's
     * start to the NEWLY active profile's key - the same mid-session leak the
     * scrobble legs close with PlaybackHistoryWriter.sessionStillActive,
     * except here it is a delayed write with no player left to check. A
     * switch is therefore a cancellation trigger: the captured profile no
     * longer being active ends the retry, because the session it belongs to
     * has been left behind and the new profile would be posting a stranger's
     * start.
     */
    private suspend fun scheduleStartRetry(
        context: Context,
        target: ScrobbleTarget,
        progress: Double,
        apiKey: String,
        profileId: String?
    ) {
        val appContext = context.applicationContext
        // NonCancellable: this runs on the FAILURE path, which is reached
        // exactly when the caller's job is on its way out (the player cancels
        // the whole Simkl+MDBList job on the next playback event). The lock
        // below is a suspension point, so without this the retry that exists
        // to recover a lost start was itself skipped whenever it was needed.
        withContext(NonCancellable) {
            sessionMutex.withLock {
                val job = sessionScope.launch {
                    for (delayMs in START_RETRY_DELAYS_MS) {
                        delay(delayMs)
                        // The session profile left: this retry belongs to a
                        // playback that is no longer the active profile's.
                        if (ProfileStorage.activeProfileId(appContext) != profileId) {
                            Log.i(TAG, "scrobble/start retry dropped: profile switched")
                            return@launch
                        }
                        // Captured at schedule time (see above) - never the
                        // newly active profile's key.
                        if (apiKey.isBlank()) return@launch
                        val body = scrobbleBody(
                            target.isMovie, target.imdbId, target.tmdbId,
                            target.season, target.episode, progress
                        ) ?: return@launch
                        if (postScrobble(apiKey, "start", body)) {
                            Log.i(TAG, "scrobble/start retry succeeded")
                            return@launch
                        }
                    }
                    Log.w(TAG, "scrobble/start gave up after retries")
                }
                // Install first, then cancel whatever it replaced: the other
                // order leaves a window in which no job is referenced at all.
                startRetryJob.getAndSet(job)?.cancel()
            }
        }
    }

    /** The playback moved on (pause / stop / clear): drop any pending retry. */
    private fun cancelStartRetry() {
        startRetryJob.getAndSet(null)?.cancel()
    }

    //
    // Body (schema: POST /scrobble/{start,pause,stop}):
    //
    //   { movie: { ids: { imdb, tmdb } }, progress: 15 }
    //   { show:  { ids: { imdb, tmdb }, season: 1, episode: 2 }, progress: 10 }
    //
    // The episode target — `season`/`episode` OR the nested
    // `season.number`/`season.episode.number` — lives INSIDE the `show`
    // object, which is the flat form the schema documents. There is no
    // top-level `season`/`episode`: the schema's only declared body fields
    // are `movie`, `show` and `progress`, so sending them beside `show`
    // left the request looking like a show with no episode at all.
    //
    // (That is exactly what the old builder did: it put them inside an
    // `apply` block on the BODY object rather than on the target, so the
    // server could never resolve the episode. Movies were unaffected —
    // their body has no episode to lose — which is why movie scrobbles and
    // the separate /sync/watched writes kept working while series never
    // appeared as live now-playing sessions.)
    private fun scrobbleBody(
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        season: Int?,
        episode: Int?,
        progress: Double
    ): JSONObject? {
        val ids = JSONObject()
        if (!imdbId.isNullOrBlank()) ids.put("imdb", imdbId)
        if (tmdbId != null && tmdbId > 0) ids.put("tmdb", tmdbId)
        if (ids.length() == 0) return null

        val target = JSONObject().put("ids", ids)
        if (!isMovie) {
            if (season != null) target.put("season", season)
            if (episode != null) target.put("episode", episode)
        }

        // `progress` is a whole percentage here, not a fraction and not a
        // high-precision double. MDBList validates it strictly — a fractional
        // value is rejected with HTTP 400 "progress: Ensure that there are no
        // more than 5 digits in total." — and the player passes a computed
        // position/length ratio scaled to 0-100, so the raw Double
        // (6.184509511134195) failed EVERY live scrobble/start|pause|stop.
        // That is why sessions never appeared in the dashboard while the
        // separate /sync/watched writes kept working. Round to whole percent;
        // the API has no sub-percent resolution to preserve.
        return JSONObject()
            .put(if (isMovie) "movie" else "show", target)
            .put("progress", mdblistScrobbleProgress(progress))
    }

    private suspend fun postScrobble(
        apiKey: String,
        action: String,
        body: JSONObject,
        /**
         * What an accepted `stop` moved. Null means it moved no watched key
         * (a partial stop), which still drops the paused-session list.
         *
         * `clear` does not take one: clearing genuinely makes the snapshot
         * unknown, and that path keeps the full invalidation.
         */
        stopSnapshotWrite: MdbListSnapshotWrite? = null
    ): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        // NonCancellable is the whole point of this function's shape. The
        // player mirrors scrobbles from the same job it scrobbles Simkl with,
        // and the very next playback event (the buffering -> playing toggle
        // on a slow start, a pause, the stop on exit) cancels that job. Simkl
        // is the first await in it and this is the second, so the mirror was
        // canceled before its request was ever sent — and because the
        // cancellation surfaced from INSIDE here, it also unwound straight
        // past the caller's own start-retry: no session on the MDBList
        // dashboard for the whole playback. A one-shot progress write must
        // not be droppable by whoever happens to cancel its parent.
        scrobbleSendMutex.withLock {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/scrobble/$action?apikey=$apiKey")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    // A scrobble is a write: it goes out even when the day's
                    // refetchable reads are spent.
                    .tag(WRITE_TAG)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(
                            TAG,
                            "scrobble/$action failed code=${response.code} " +
                                "body=$body resp=" +
                                response.body?.string().orEmpty().take(200)
                        )
                        // Diagnostics: the last outcome of this leg, with the
                        // status and nothing else (spec C11).
                        com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                            kind = "scrobble",
                            tracker = "mdblist",
                            ok = false,
                            detail = "HTTP ${response.code}"
                        )
                    } else {
                        // The body is logged too: "did the request even get
                        // sent, and with which ids" is the first question
                        // every "scrobbling doesn't show up" report needs.
                        // Log.i, not Log.d: -assumenosideeffects strips Log.d
                        // from release builds — exactly the build a
                        // "scrobbling doesn't show up" report comes from.
                        Log.i(TAG, "scrobble/$action ok body=$body")
                        com.kennyb1201.kbstream.data.reporting.TrackerHealth.note(
                            kind = "scrobble",
                            tracker = "mdblist",
                            ok = true
                        )
                        // Only "stop"/"clear" can change the watched state;
                        // start/pause just move the playhead. Invalidating the
                        // snapshot on every one of them re-downloaded the
                        // ENTIRE paginated history per playback event, which
                        // was the biggest spender of the daily key - and even
                        // the two that can change it now move only their own
                        // keys (see [MdbListSnapshotWrite]).
                        when (action) {
                            // A completed stop is a history write the app knows
                            // the ids of; a partial one leaves history alone but
                            // still moves the title out of the paused list.
                            "stop" -> if (stopSnapshotWrite != null) {
                                applySnapshotWrite(apiKey, stopSnapshotWrite)
                            } else {
                                dropPlaybackCache()
                            }
                            // Clearing makes the snapshot genuinely unknown.
                            "clear" -> invalidateWatchedSnapshot()
                        }
                    }
                    response.isSuccessful
                }
            }.getOrDefault(false)
        }
    }

    /**
     * Start (or resume) a scrobble session. Returns true on HTTP 2xx.
     *
     * A failure here is retried in the background (see
     * [scheduleStartRetry]) so a start that lost the player's cancellation
     * race still creates the session.
     */
    suspend fun scrobbleStart(
        context: Context,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null,
        progress: Double
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val body = scrobbleBody(isMovie, imdbId, tmdbId, season, episode, progress)
            ?: return false.also {
                // Neither id resolved (a TVDB-only parent whose TMDB lookup
                // failed): say so, instead of the silence that made this look
                // like "live scrobbling just doesn't work".
                Log.w(TAG, "scrobble/start skipped: no imdb/tmdb id")
            }
        val ok = postScrobble(apiKey, "start", body)
        if (ok) {
            cancelStartRetry()
        } else {
            scheduleStartRetry(
                context = context,
                target = ScrobbleTarget(isMovie, imdbId, tmdbId, season, episode),
                progress = progress,
                // The SESSION profile's key and id, resolved while that
                // profile was still the active one (this call runs on the
                // player's thread for the session's own start).
                apiKey = apiKey,
                profileId = ProfileStorage.activeProfileId(context)
            )
        }
        return ok
    }

    /** Pause the session, saving progress (>= 80% marks watched server-side). */
    suspend fun scrobblePause(
        context: Context,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null,
        progress: Double
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val body = scrobbleBody(isMovie, imdbId, tmdbId, season, episode, progress)
            ?: return false.also { Log.w(TAG, "scrobble/pause skipped: no imdb/tmdb id") }
        val ok = postScrobble(apiKey, "pause", body)
        cancelStartRetry()
        return ok
    }

    /**
     * Stop the session. The server marks the item watched at >= 80% and
     * otherwise keeps it as a paused (Continue Watching) session, so no
     * separate watched call is needed for player-initiated completions.
     */
    suspend fun scrobbleStop(
        context: Context,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null,
        progress: Double
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val body = scrobbleBody(isMovie, imdbId, tmdbId, season, episode, progress)
            ?: return false.also { Log.w(TAG, "scrobble/stop skipped: no imdb/tmdb id") }
        val ok = postScrobble(
            apiKey,
            "stop",
            body,
            // Only a stop that COMPLETED the title moved a watched key; below
            // the threshold the API keeps it as a paused session and the
            // snapshot is untouched.
            stopSnapshotWrite = if (mdbListStopCompletes(progress)) {
                if (isMovie) {
                    MdbListSnapshotWrite(addMovies = mdbListIdKeys(imdbId, tmdbId))
                } else {
                    MdbListSnapshotWrite(
                        addShows = mdbListIdKeys(imdbId, tmdbId),
                        addEpisodes = mdbListEpisodeKeys(imdbId, tmdbId, season, episode),
                        addShowAliases = mdbListShowAliases(imdbId, tmdbId)
                    )
                }
            } else null
        )
        cancelStartRetry()
        return ok
    }

/**
     * Delete the paused scrobble session for a title (Continue Watching
     * removal). The clear endpoint targets the session's movie/episode —
     * same body shape as pause/stop minus progress — rather than taking a
     * session id, so it needs the same ids/season/episode the other
     * scrobble calls carry.
     */
    suspend fun scrobbleClear(
        context: Context,
        isMovie: Boolean,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val body = scrobbleBody(isMovie, imdbId, tmdbId, season, episode, 0.0)
            ?: return false
        body.remove("progress")
        val ok = postScrobble(apiKey, "clear", body)
        cancelStartRetry()
        return ok
    }

    // ------------------------------------------------------------------
    // Sync section — direct history writes and paused-session reads.
    // ------------------------------------------------------------------

    internal fun idsNode(imdbId: String?, tmdbId: Int?): JSONObject? {
        val ids = JSONObject()
        if (!imdbId.isNullOrBlank()) ids.put("imdb", imdbId)
        if (tmdbId != null && tmdbId > 0) ids.put("tmdb", tmdbId)
        return if (ids.length() == 0) null else ids
    }

    /**
     * POST /sync/watched — record a completed movie ("movie") or a single
     * episode ("episode", needs season+episode). Watched-at is "now".
     */
    suspend fun pushWatched(
        context: Context,
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null,
        /** False for a queue replay: the write is already queued (G10 F2). */
        queueWhenRetryable: Boolean = true
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val ids = idsNode(imdbId, tmdbId) ?: return false
        val now = java.time.Instant.now().toString()
        val isMovie = mediaType.lowercase() == "movie"

        val payload = when (mediaType.lowercase()) {
            "movie" -> JSONObject().put(
                "movies",
                JSONArray().put(JSONObject().put("ids", ids).put("watched_at", now))
            )
            "episode" -> episodeWatchedPayload(
                ids,
                season,
                listOfNotNull(episode?.takeIf { it >= 0 }),
                now
            )
                ?: return false
            else -> return false
        }
        // The write's own ids ARE the snapshot keys that move. A movie moves a
        // movie key; a single episode proves the show is started and moves its
        // own episode key, the same two sets the download walk fills.
        val write = if (isMovie) {
            MdbListSnapshotWrite(addMovies = mdbListIdKeys(imdbId, tmdbId))
        } else {
            MdbListSnapshotWrite(
                addShows = mdbListIdKeys(imdbId, tmdbId),
                addEpisodes = mdbListEpisodeKeys(imdbId, tmdbId, season, episode),
                addShowAliases = mdbListShowAliases(imdbId, tmdbId)
            )
        }

        val outcome = postSyncOutcome(
            apiKey = apiKey,
            url = "$BASE/sync/watched?apikey=$apiKey",
            payload = payload
        ) {
            applySnapshotWrite(apiKey, write)
        }
        return when (outcome) {
            MdbListWriteOutcome.LANDED -> {
                requestCompletionDrain(context)
                true
            }

            MdbListWriteOutcome.RETRYABLE -> queueCompletion(
                context = context,
                kind = if (isMovie) {
                    MdbListCompletionKind.PUSH_MOVIE
                } else {
                    MdbListCompletionKind.PUSH_EPISODES
                },
                imdbId = imdbId,
                tmdbId = tmdbId,
                season = season ?: 0,
                episodes = if (isMovie) emptyList() else listOfNotNull(episode?.takeIf { it >= 0 }),
                queueWhenRetryable = queueWhenRetryable
            )

            MdbListWriteOutcome.REFUSED -> false
        }
    }

    /**
     * POST /sync/watched — record a WHOLE show as watched from its show ids
     * alone (a `shows` entry with no seasons/episodes). MDBList expands that
     * server-side across the show's episodes, exactly like the ids-only
     * `shows` body [/sync/watched/remove] already relies on — so a poster
     * "Mark as Watched" on a series is one call, without the app having to
     * know the season/episode list first (which is the data a long-press on
     * a poster never has).
     */
    suspend fun pushWatchedShow(
        context: Context,
        imdbId: String?,
        tmdbId: Int?,
        /** False for a queue replay: the write is already queued (G10 F2). */
        queueWhenRetryable: Boolean = true
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val ids = idsNode(imdbId, tmdbId) ?: return false
        val payload = JSONObject().put(
            "shows",
            JSONArray().put(
                JSONObject()
                    .put("ids", ids)
                    .put("watched_at", java.time.Instant.now().toString())
            )
        )
        val outcome = postSyncOutcome(
            apiKey = apiKey,
            url = "$BASE/sync/watched?apikey=$apiKey",
            payload = payload
        ) {
            // One show key: the server expands the show into its episodes, and
            // the local snapshot cannot enumerate them from an ids-only body.
            applySnapshotWrite(
                apiKey,
                MdbListSnapshotWrite(
                    addShows = mdbListIdKeys(imdbId, tmdbId),
                    addShowAliases = mdbListShowAliases(imdbId, tmdbId)
                )
            )
        }
        return when (outcome) {
            MdbListWriteOutcome.LANDED -> {
                requestCompletionDrain(context)
                true
            }

            MdbListWriteOutcome.RETRYABLE -> queueCompletion(
                context = context,
                kind = MdbListCompletionKind.PUSH_SHOW,
                imdbId = imdbId,
                tmdbId = tmdbId,
                queueWhenRetryable = queueWhenRetryable
            )

            MdbListWriteOutcome.REFUSED -> false
        }
    }

    /**
     * Episode watch pushes/removes use the nested Trakt-compatible shape:
     * {shows: [{ids, seasons: [{number, episodes: [{number}]}]}]}. The
     * top-level `episodes` array on /sync/watched matches by episode-level
     * TMDB/TVDB ids, which the app never has — season/episode numbers on
     * the show's ids are what we can always provide.
     */
    private fun episodeWatchedPayload(
        showIds: JSONObject,
        season: Int?,
        episodes: List<Int>,
        watchedAt: String
    ): JSONObject? {
        if (season == null || season < 0 || episodes.isEmpty()) {
            return null
        }
        val episodeEntries = JSONArray()
        for (episode in episodes) {
            if (episode < 0) continue
            val episodeEntry = JSONObject().put("number", episode)
            if (watchedAt.isNotBlank()) {
                episodeEntry.put("watched_at", watchedAt)
            }
            episodeEntries.put(episodeEntry)
        }
        if (episodeEntries.length() == 0) return null
        val seasonEntry = JSONObject()
            .put("number", season)
            .put("episodes", episodeEntries)
        return JSONObject().put(
            "shows",
            JSONArray().put(
                JSONObject().put("ids", showIds).put(
                    "seasons",
                    JSONArray().put(seasonEntry)
                )
            )
        )
    }

    /**
     * Queues a history push that was attempted and did not land (spec
     * 2026-11-29, audit G10 F2).
     *
     * The one door for all three pushes. Returns what the caller must answer:
     * true when the write is now the queue's problem (the Simkl F2 contract - the
     * players' latch must stop re-posting it), false when there is no queue to
     * hold it or this is a drain replay.
     *
     * Only RETRYABLE failures reach this: a blank key or an unusable id returned
     * before the POST, and a 4xx that is not a 429 is MDBList's own refusal.
     */
    private fun queueCompletion(
        context: Context,
        kind: MdbListCompletionKind,
        imdbId: String?,
        tmdbId: Int?,
        season: Int = 0,
        episodes: List<Int> = emptyList(),
        queueWhenRetryable: Boolean = true
    ): Boolean {
        if (!queueWhenRetryable) return false
        val queued =
            MdbListCompletionQueue.enqueue(
                context,
                MdbListCompletionEntry(
                    kind = kind.name,
                    imdbId = imdbId.orEmpty(),
                    tmdbId = tmdbId,
                    season = season,
                    episodes = episodes,
                    profileId = ProfileStorage.effectiveProfileId(AppContextHolder.appContext).orEmpty(),
                    enqueuedAt = System.currentTimeMillis()
                )
            )
        if (queued) {
            Log.i(
                TAG,
                "${kind.name} queued: the write did not land, so it drains instead of " +
                    "dying with the session"
            )
            MdbListCompletionQueue.requestDrain(context)
        }
        return queued
    }

    /** An unmark takes back the queued pushes it would undo (G10 F3). */
    private fun cancelQueuedPushes(
        context: Context,
        imdbId: String?,
        tmdbId: Int?,
        kind: MdbListCompletionKind,
        season: Int = 0,
        episodes: List<Int> = emptyList()
    ) {
        MdbListCompletionQueue.cancelQueuedPushes(
            context = context,
            imdbId = imdbId.orEmpty(),
            tmdbId = tmdbId,
            kind = kind,
            season = season,
            episodes = episodes
        )
    }

    /** A write that LANDED is proof the leg is open: let the queue move. */
    private fun requestCompletionDrain(context: Context) {
        MdbListCompletionQueue.requestDrain(context)
    }

    /**
     * Replays one queued completion through the same impl that would have sent
     * it live, with queueing off so a false here means "not delivered" and the
     * drain keeps the entry.
     *
     * A batch entry replays through the batch endpoint even when the player's
     * original call carried one episode: the server effect is identical, and one
     * path is one thing to reason about.
     */
    internal suspend fun replayQueuedCompletion(
        context: Context,
        entry: MdbListCompletionEntry
    ): Boolean = when (entry.kindOrNull) {
        MdbListCompletionKind.PUSH_MOVIE -> pushWatched(
            context = context,
            mediaType = "movie",
            imdbId = entry.imdbId.ifBlank { null },
            tmdbId = entry.tmdbId,
            queueWhenRetryable = false
        )

        MdbListCompletionKind.PUSH_SHOW -> pushWatchedShow(
            context = context,
            imdbId = entry.imdbId.ifBlank { null },
            tmdbId = entry.tmdbId,
            queueWhenRetryable = false
        )

        MdbListCompletionKind.PUSH_EPISODES -> pushWatchedEpisodes(
            context = context,
            imdbId = entry.imdbId.ifBlank { null },
            tmdbId = entry.tmdbId,
            season = entry.season,
            episodes = entry.episodes,
            queueWhenRetryable = false
        )

        // A kind this build does not know: the blob outlived a rename. The drain
        // skips those entries before it gets here.
        null -> false
    }

    /** Shared OkHttp POST for the /sync/watched[-/remove] endpoints. */
    private suspend fun postSync(
        apiKey: String,
        url: String,
        payload: JSONObject,
        /**
         * The add endpoints (/watchlist/items/add, /lists/{id}/items/add)
         * answer 200 with {added, existing, not_found}: an item the API could
         * not resolve still comes back 200, with the id in `not_found` and
         * nothing added. Reading the status code alone is what let a rejected
         * "add to watchlist" render as a saved one.
         */
        validateAddResult: Boolean = false,
        /**
         * What this write moved, applied only once the API accepted it.
         *
         * Required rather than defaulted: every write here knows exactly which
         * keys it touched, and the old blanket
         * [invalidateWatchedSnapshot] re-downloaded the whole history to learn
         * them again (see [MdbListSnapshotWrite]). A write that genuinely
         * cannot name its effect has to pass that call explicitly and say why.
         */
        onAccepted: () -> Unit
    ): Boolean = postSyncOutcome(apiKey, url, payload, validateAddResult, onAccepted) ==
        MdbListWriteOutcome.LANDED

    /**
     * The same POST, answering WHAT happened rather than just whether it landed.
     *
     * The completion queue needs the difference between "MDBList refused this
     * write" and "this write never reached MDBList" (spec 2026-11-29, G10 F2):
     * only the second is queued, because only the second can be fixed by asking
     * again. An exception is a transport failure - RETRYABLE - while a 4xx that
     * is not a 429 is MDBList's own no.
     */
    private suspend fun postSyncOutcome(
        apiKey: String,
        url: String,
        payload: JSONObject,
        validateAddResult: Boolean = false,
        onAccepted: () -> Unit
    ): MdbListWriteOutcome = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                // Every /sync/watched, list and watchlist write lands here, and
                // every one of them is a state change the user asked for:
                // writes are never budget-skipped.
                .tag(WRITE_TAG)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val code = response.code
                if (!response.isSuccessful) {
                    Log.w(TAG, "sync post failed code=$code ${text.take(200)}")
                    return@use if (
                        code == 429 || code == MDBLIST_LOCAL_BUDGET_CODE || code >= 500
                    ) {
                        MdbListWriteOutcome.RETRYABLE
                    } else {
                        MdbListWriteOutcome.REFUSED
                    }
                }
                // The write landed: move only what it moved. A failed write
                // touches neither copy.
                onAccepted()
                if (!validateAddResult) return@use MdbListWriteOutcome.LANDED

                val root = runCatching { JSONObject(text) }.getOrNull()
                    ?: return@use MdbListWriteOutcome.LANDED
                val added = root.optInt("added", 0)
                val existing = root.optInt("existing", 0)
                val notFound = root.optInt("not_found", 0)
                if (added == 0 && existing == 0 && notFound > 0) {
                    Log.w(
                        TAG,
                        "add resolved nothing: not_found=$notFound ${text.take(200)}"
                    )
                    return@use MdbListWriteOutcome.REFUSED
                }
                MdbListWriteOutcome.LANDED
            }
        }.getOrDefault(MdbListWriteOutcome.RETRYABLE)
    }

    /**
     * The remove sibling of [postSyncOutcome]: the body's deleted/not-found
     * counts decide LANDED, and the snapshot write fires only on LANDED so an
     * unresolved remove cannot make a stale read re-tick the episodes.
     */
    private suspend fun postRemoveOutcome(
        apiKey: String,
        url: String,
        payload: JSONObject,
        onLanded: () -> Unit
    ): TrackerRemoveResult = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .tag(WRITE_TAG)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val code = response.code
                if (!response.isSuccessful) {
                    Log.w(TAG, "sync remove failed code=$code ${text.take(200)}")
                    return@use trackerRemoveHttpFailure(code)
                }
                val result = TrackerRemoveResponseRules.resultFromBody(text)
                if (result.isLanded) {
                    onLanded()
                } else {
                    Log.w(
                        TAG,
                        "sync remove unresolved ${result.detail.orEmpty()} ${text.take(200)}".trim()
                    )
                }
                result
            }
        }.getOrDefault(TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "threw"))
    }

    /**
     * POST /sync/watched — record several episodes of one season in a
     * single call (season mark / mark-previous mirrors). Watched-at is
     * "now" for every episode in the batch.
     */
    suspend fun pushWatchedEpisodes(
        context: Context,
        imdbId: String?,
        tmdbId: Int?,
        season: Int,
        episodes: List<Int>,
        /** False for a queue replay: the write is already queued (G10 F2). */
        queueWhenRetryable: Boolean = true
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val ids = idsNode(imdbId, tmdbId) ?: return false
        val payload = episodeWatchedPayload(
            ids,
            season,
            episodes,
            java.time.Instant.now().toString()
        ) ?: return false
        val outcome = postSyncOutcome(
            apiKey = apiKey,
            url = "$BASE/sync/watched?apikey=$apiKey",
            payload = payload
        ) {
            applySnapshotWrite(
                apiKey,
                MdbListSnapshotWrite(
                    // The episodes prove the show is started, exactly as the
                    // download walk reads a `shows` entry.
                    addShows = mdbListIdKeys(imdbId, tmdbId),
                    addEpisodes = mdbListEpisodeKeys(imdbId, tmdbId, season, episodes),
                    addShowAliases = mdbListShowAliases(imdbId, tmdbId)
                )
            )
        }
        return when (outcome) {
            MdbListWriteOutcome.LANDED -> {
                requestCompletionDrain(context)
                true
            }

            MdbListWriteOutcome.RETRYABLE -> queueCompletion(
                context = context,
                kind = MdbListCompletionKind.PUSH_EPISODES,
                imdbId = imdbId,
                tmdbId = tmdbId,
                season = season,
                episodes = episodes,
                queueWhenRetryable = queueWhenRetryable
            )

            MdbListWriteOutcome.REFUSED -> false
        }
    }

    /**
     * POST /sync/watched/remove — clear several episodes of one season
     * in a single call (season unmark / mark-previous-unwatched mirrors).
     */
    suspend fun removeWatchedEpisodes(
        context: Context,
        imdbId: String?,
        tmdbId: Int?,
        season: Int,
        episodes: List<Int>
    ): TrackerRemoveResult {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        val ids = idsNode(imdbId, tmdbId)
            ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "unparseable id")
        val payload = episodeWatchedPayload(ids, season, episodes, "")
            ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "no episodes")
        // An unmark takes back the queued episode pushes it covers, before it
        // fires (G10 F3): a queued push landing after the unmark would
        // resurrect the episodes the viewer just cleared. Removes are never
        // queued themselves.
        cancelQueuedPushes(
            context = context,
            imdbId = imdbId,
            tmdbId = tmdbId,
            kind = MdbListCompletionKind.PUSH_EPISODES,
            season = season,
            episodes = episodes
        )
        return postRemoveOutcome(
            apiKey,
            "$BASE/sync/watched/remove?apikey=$apiKey",
            payload
        ) {
            applySnapshotWrite(
                apiKey,
                MdbListSnapshotWrite(
                    // The show key stays: removing episodes does not un-start a
                    // show whose other episodes are still on record.
                    removeEpisodes = mdbListEpisodeKeys(imdbId, tmdbId, season, episodes)
                )
            )
        }
    }

    /**
     * POST /sync/watched/remove — clear watched history for a movie or a
     * single episode (mark-as-unwatched mirror).
     */
    suspend fun removeWatched(
        context: Context,
        mediaType: String,
        imdbId: String?,
        tmdbId: Int?,
        season: Int? = null,
        episode: Int? = null
    ): TrackerRemoveResult {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        val ids = idsNode(imdbId, tmdbId)
            ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "unparseable id")

        val payload = when (mediaType.lowercase()) {
            "movie" -> JSONObject().put(
                "movies",
                JSONArray().put(JSONObject().put("ids", ids))
            )
            "episode" -> episodeWatchedPayload(
                ids,
                season,
                listOfNotNull(episode?.takeIf { it >= 0 }),
                ""
            ) ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "no episode")
            else -> return TrackerRemoveResult(TrackerRemoveOutcome.FAILED, "bad media type")
        }

        // An unmark takes back the queued push it undoes (G10 F3), before the
        // removal fires: the intent - not watched - cancels the queue
        // whatever this request answers. A removal is never queued.
        cancelQueuedPushes(
            context = context,
            imdbId = imdbId,
            tmdbId = tmdbId,
            kind = if (mediaType.lowercase() == "movie") {
                MdbListCompletionKind.PUSH_MOVIE
            } else {
                MdbListCompletionKind.PUSH_EPISODES
            },
            season = season ?: 0,
            episodes = listOfNotNull(episode?.takeIf { it >= 0 })
        )

        return postRemoveOutcome(
            apiKey,
            "$BASE/sync/watched/remove?apikey=$apiKey",
            payload
        ) {
            applySnapshotWrite(
                apiKey,
                if (mediaType.lowercase() == "movie") {
                    MdbListSnapshotWrite(removeMovies = mdbListIdKeys(imdbId, tmdbId))
                } else {
                    MdbListSnapshotWrite(
                        removeEpisodes = mdbListEpisodeKeys(imdbId, tmdbId, season, episode)
                    )
                }
            )
        }
    }

    /**
     * POST /sync/watched/remove — clear a whole show from watch history
     * (ids-only body, no seasons/episodes needed).
     */
    suspend fun removeWatchedShow(
        context: Context,
        imdbId: String?,
        tmdbId: Int?
    ): TrackerRemoveResult {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED)
        val ids = idsNode(imdbId, tmdbId)
            ?: return TrackerRemoveResult(TrackerRemoveOutcome.NOT_CONFIGURED, "unparseable id")
        val payload = JSONObject().put(
            "shows",
            JSONArray().put(JSONObject().put("ids", ids))
        )
        // A whole-show unmark cancels everything queued for that show (G10 F3).
        cancelQueuedPushes(
            context = context,
            imdbId = imdbId,
            tmdbId = tmdbId,
            kind = MdbListCompletionKind.PUSH_SHOW
        )
        return postRemoveOutcome(
            apiKey,
            "$BASE/sync/watched/remove?apikey=$apiKey",
            payload
        ) {
            // The ids-only remove clears every episode server-side, so the
            // episode keys under both of the show's forms go with it.
            applySnapshotWrite(
                apiKey,
                MdbListSnapshotWrite(removeShows = mdbListIdKeys(imdbId, tmdbId))
            )
        }
    }

    /**
     * GET /sync/playback — every paused playback session on the account.
     * Parsed leniently: movies carry {movie:{ids,title}}; episodes carry
     * {episode:{ids,title,...}, show:{ids}} with season/episode numbers on
     * the episode node when present.
     */
    suspend    fun getPlaybackSessions(context: Context): List<MdbListPlaybackItem> {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return emptyList()
        cachedPlayback?.let { fresh ->
            // An EMPTY cached list is worth honouring too, for a shorter
            // window. "This account has no paused sessions" is the common
            // answer, and it used to cost a request on every Detail open and
            // every Continue Watching build - spending the 1,000/day key on
            // nothing. The short TTL keeps a pause made on another device
            // visible within minutes instead of a quarter of an hour.
            val ttl =
                if (fresh.isEmpty()) PLAYBACK_EMPTY_TTL_MS else PLAYBACK_TTL_MS
            if (
                cachedPlaybackKey == apiKey &&
                System.currentTimeMillis() - cachedPlaybackAt < ttl
            ) {
                return fresh
            }
        }
        return withContext(Dispatchers.IO) {
            val diskKey = playbackDiskKey(apiKey)
            jsonCacheDao?.getByKey(diskKey)?.let { row ->
                // The stored row may legitimately be empty (no paused
                // sessions); it is served on the same short negative TTL that
                // the memory answer gets, so a cold start does not re-download
                // "nothing" on every launch either.
                val parsed = runCatching { playbackJsonAdapter.fromJson(row.json) }.getOrNull()
                val ttl =
                    if (parsed.isNullOrEmpty()) PLAYBACK_EMPTY_TTL_MS else PLAYBACK_DISK_TTL_MS
                if (parsed != null && System.currentTimeMillis() - row.updatedAt < ttl) {
                    cachedPlayback = parsed
                    cachedPlaybackAt = System.currentTimeMillis()
                    cachedPlaybackKey = apiKey
                    return@withContext parsed
                }
            }
            val fetched = runCatching {
                val request = Request.Builder()
                    .url("$BASE/sync/playback?apikey=$apiKey")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    // null, not emptyList(): a non-2xx is a failure to
                    // know, and the caller below must not cache it as
                    // "no paused sessions".
                    if (!response.isSuccessful) return@use null
                    val root = JSONArray(response.body?.string().orEmpty())
                    val out = mutableListOf<MdbListPlaybackItem>()
                    for (i in 0 until root.length()) {
                        val session = root.optJSONObject(i) ?: continue
                        val isMovie =
                            session.optString("type", "movie") == "movie" ||
                                session.optJSONObject("movie") != null
                        val node =
                            session.optJSONObject(if (isMovie) "movie" else "episode")
                                ?: session.optJSONObject("show")
                                ?: continue
                        val ids = node.optJSONObject("ids")
                        val imdbId = ids?.optString("imdb")
                            ?.takeIf { it.startsWith("tt") }
                        val tmdbId = ids?.optInt("tmdb", -1)?.takeIf { it > 0 }
                        if (imdbId == null && tmdbId == null) continue

                        val showNode = session.optJSONObject("show")
                        out += MdbListPlaybackItem(
                            sessionId = session.optInt("id", i),
                            progress = session.optDouble("progress", 0.0),
                            isMovie = isMovie,
                            imdbId = imdbId,
                            tmdbId = tmdbId,
                            title = node.optString("title", "")
                                .ifBlank {
                                    showNode?.optString("title", "").orEmpty().ifBlank { null }
                                },
                            updatedAtMs =
                                session.optLong("updated_at_ts", 0L)
                                    .takeIf { it > 0 }
                                    ?: runCatching {
                                        java.time.Instant.parse(
                                            session.optString("updated_at")
                                        ).toEpochMilli()
                                    }.getOrDefault(0L),
                            runtimeMinutes = session.optInt("runtime", 0),
                            season = if (isMovie) null
                            else node.optInt("season", -1).takeIf { it >= 0 }
                                ?: session.optInt("season", -1).takeIf { it >= 0 },
                            // A session the tracker could not place is written
                            // with episode 0, which is not an episode. Read as
                            // one it put "S02 · E00" on the rail and opened a
                            // season of blank chips - see EpisodeNumbering.
                            episode = if (isMovie) null
                            else namedEpisodeNumber(
                                node.optInt("number", -1).takeIf { it >= 0 }
                                    ?: session.optInt("episode", -1).takeIf { it >= 0 }
                            )
                        )
                    }
                    out
                }
            }.getOrNull()
            // A5: a parked/failed read is a did-not-answer, not "no paused
            // sessions". Throwing lets the caller mark the leg Failed and
            // preserve its previous slot instead of arriving an empty answer
            // that wipes it. Nothing is cached on failure.
            if (fetched == null) {
                throw IllegalStateException("MDBList playback did not answer")
            }
            cachedPlayback = fetched
            cachedPlaybackAt = System.currentTimeMillis()
            cachedPlaybackKey = apiKey
            val key = playbackDiskKey(apiKey)
            val at = cachedPlaybackAt
            runCatchingCancellable {
                jsonCacheDao?.upsert(
                    TmdbJsonCacheEntity(
                        key = key,
                        json = playbackJsonAdapter.toJson(fetched),
                        updatedAt = at
                    )
                )
            }
            fetched
        }
    }

    /**
     * GET /sync/watched — full watched-history snapshot for the badge
     * layer. Parses the TOP-LEVEL movies/shows/episodes arrays (episodes
     * are not nested under shows in this API) and follows `cursor`
     * pagination so large histories aren't silently truncated at the
     * first 100-item page.
     */
    suspend fun getWatchedSnapshot(
        context: Context,
        forceRefresh: Boolean = false
    ): MdbListWatchedSnapshot =
        readWatchedSnapshot(context, forceRefresh) ?: MdbListWatchedSnapshot()

    /**
     * [getWatchedSnapshot] saying whether it could answer at all.
     *
     * The calendar's show set needs the difference (spec 2026-11-30, audit L5):
     * a folder of legs that all "answered" an empty snapshot reports itself as
     * a profile that tracks nothing, which is exactly the copy that told a
     * connected-but-offline viewer to connect a tracker. Null is the
     * did-not-answer arm [readWatchedSnapshot] already documents.
     */
    suspend fun watchedSnapshotOrNull(
        context: Context,
        forceRefresh: Boolean = false
    ): MdbListWatchedSnapshot? =
        readWatchedSnapshot(context, forceRefresh)

    /**
     * [getWatchedSnapshot], saying whether it could answer at all.
     *
     * Null means nothing was obtained: no key, a spent budget with no cached
     * copy, a failed walk with no stale copy to fall back on. An EMPTY snapshot
     * means the opposite - a body was obtained and the account holds nothing -
     * which is an answer, and the difference is what keeps a failed read from
     * emptying the Detail screen's ticks (spec 2026-11-23, F1). Serving the
     * stale copy IS an answer: it is the last thing the account said.
     */
    private suspend fun readWatchedSnapshot(
        context: Context,
        forceRefresh: Boolean = false
    ): MdbListWatchedSnapshot? {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return null
        lastWatchedSnapshotStale = false

        // A budget block means the day's allowance is gone: the interceptor
        // answers every attempt with the same synthetic 429, so re-entering
        // the download path can only produce the retry storm. Answer from
        // what is already in hand instead - stale if there is one, and a
        // did-not-answer if there is not - for as long as the block is fresh.
        //
        // Deliberately ahead of the disk layer and regardless of
        // [forceRefresh]: a refresh cannot conjure an allowance that has been
        // spent, and the stamp is per key, so a profile that still has quota
        // is unaffected.
        if (budgetBlockedKey == apiKey &&
            isBudgetBlockActive(budgetBlockedAt, System.currentTimeMillis(), SNAPSHOT_TTL_MS)
        ) {
            lastWatchedSnapshotStale = true
            return cachedSnapshot?.takeIf { cachedSnapshotKey == apiKey }
        }

        // Fast path: a fresh cached snapshot answers instantly, so series
        // detail loads never block on the full-history download. It only
        // counts when the KEY matches: the cache is per object, the key is
        // per profile (see [cachedSnapshotKey]).
        val cached = cachedSnapshot
        if (!forceRefresh && cached != null &&
            cachedSnapshotKey == apiKey &&
            System.currentTimeMillis() - cachedSnapshotAt < SNAPSHOT_TTL_MS
        ) {
            return cached
        }

        // Disk layer: this downloads the WHOLE history page by page, so a
        // restart inside the disk window must not pay for it again.
        if (!forceRefresh) {
            val diskKey = snapshotDiskKey(apiKey)
            val diskHit = withContext(Dispatchers.IO) {
                jsonCacheDao?.getByKey(diskKey)?.let { row ->
                    if (System.currentTimeMillis() - row.updatedAt < SNAPSHOT_DISK_TTL_MS) {
                        runCatching { snapshotJsonAdapter.fromJson(row.json) }.getOrNull()
                            ?.takeIf { !it.isEmpty }
                    } else null
                }
            }
            if (diskHit != null) {
                cachedSnapshot = diskHit
                cachedSnapshotAt = System.currentTimeMillis()
                cachedSnapshotKey = apiKey
                return diskHit
            }
        }

        return snapshotMutex.withLock {
            // The generation this fetch started under. An invalidate landing
            // while the download is in flight wins, or the pre-mark blob is
            // written back and serves stale badges for the whole TTL
            // (LS-P2-14).
            val generationAtStart = snapshotGeneration
            // Re-check inside the lock: a parallel caller may have just
            // refreshed it while this one waited.
            val fresh = cachedSnapshot
            if (!forceRefresh && fresh != null &&
                cachedSnapshotKey == apiKey &&
                System.currentTimeMillis() - cachedSnapshotAt < SNAPSHOT_TTL_MS
            ) {
                return@withLock fresh
            }

            val movieKeys = mutableSetOf<String>()
            val startedShowKeys = mutableSetOf<String>()
            val episodeKeys = mutableSetOf<String>()
            // The show-level pairing the two id sets throw away (see
            // MdbListWatchedSnapshot.showIdAliases).
            val showIdAliases = linkedMapOf<String, String>()

            // Set when the loop is turned away by the local budget
            // interceptor. Answered after the download unwinds rather than
            // from inside it, so the write-back below is never reached for a
            // block: this path serves the snapshot already in hand and only
            // stamps the time, as the cache comment there says.
            var blockedByLocalBudget = false

            // Set when a page anywhere in the walk answers non-2xx. The walk
            // stops and the stale copy is served (see the return below): the
            // old code returned an EMPTY snapshot from here, which blanked
            // every MDBList-fed badge until the next good refresh - the very
            // copy the budget-block path in this same function serves on
            // purpose.
            var failedMidWalk = false

            val result = withContext(Dispatchers.IO) {
            runCatching {
                var cursor: String? = null
                var guard = 0
                var root: JSONObject?
                do {
                    val url = buildString {
                        append("$BASE/sync/watched?apikey=$apiKey&limit=1000")
                        if (!cursor.isNullOrBlank()) {
                            append("&cursor=")
                            append(java.net.URLEncoder.encode(cursor, "UTF-8"))
                        }
                    }
                    root = client.newCall(
                        Request.Builder().url(url).get().build()
                    ).execute().use { response ->
                        if (!response.isSuccessful) {
                            // The interceptor's synthetic 429 is not a failed
                            // request, it is a spent budget: retrying cannot
                            // bring the day's allowance back, so the transient
                            // path below (empty result, nothing cached, caller
                            // retries) is exactly the storm. Matched on the
                            // exact message - a real MDBList 429 is still
                            // transient and keeps that path.
                            if (isLocalBudgetBlock(response.code, response.message)) {
                                Log.w(TAG, "sync/watched blocked by the local MDBList budget")
                                blockedByLocalBudget = true
                            } else {
                                failedMidWalk = true
                                Log.w(
                                    TAG,
                                    "sync/watched failed code=${response.code} " +
                                        response.body?.string().orEmpty().take(200)
                                )
                            }
                            null
                        } else {
                            JSONObject(response.body?.string().orEmpty())
                        }
                    } ?: break

                    root.optJSONArray("movies")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val entry = arr.optJSONObject(i) ?: continue
                            val ids = entry.optJSONObject("movie")?.optJSONObject("ids")
                                ?: entry.optJSONObject("ids")
                                ?: continue
                            addKey(ids, movieKeys)
                        }
                    }

                    root.optJSONArray("shows")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val entry = arr.optJSONObject(i) ?: continue
                            val ids = entry.optJSONObject("show")?.optJSONObject("ids")
                                ?: entry.optJSONObject("ids")
                                ?: continue
                            // Show entries only prove progress; completed
                            // state comes from the episode entries.
                            addKey(ids, startedShowKeys)
                            addShowAlias(ids, showIdAliases)
                        }
                    }

                    root.optJSONArray("episodes")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val entry = arr.optJSONObject(i) ?: continue
                            val season = entry.optInt("season", -1)
                            val number = entry.optInt("number", entry.optInt("episode", -1))
                            val ids = entry.optJSONObject("ids")
                                ?: entry.optJSONObject("show")?.optJSONObject("ids")
                                ?: continue
                            if (season >= 0 && number >= 0) {
                                addKey(ids, episodeKeys, suffix = ":$season:$number")
                            }
                            // An episode entry's ids are the SHOW's ids, so a
                            // show that only ever appears through its episodes
                            // still yields its pairing.
                            addShowAlias(ids, showIdAliases)
                        }
                    }

                    cursor = root.optJSONObject("pagination")
                        ?.optString("next_cursor")
                        ?.takeIf { it.isNotBlank() }
                    guard += 1
                } while (cursor != null && guard < 50)

                // A spend budget stops the walk up front: the caller's block
                // path below owns that answer.
                if (blockedByLocalBudget) return@withContext null

                if (failedMidWalk) {
                    lastWatchedSnapshotStale = true
                    // A PARTIAL snapshot is not an option - a key that is not
                    // in it reads as "not watched", so half a history flips
                    // badges the wrong way. Serve the last good copy instead:
                    // memory first, then the disk row at ANY age.
                    val stale = cachedSnapshot?.takeIf { cachedSnapshotKey == apiKey }
                        ?: jsonCacheDao?.getByKey(snapshotDiskKey(apiKey))?.let { row ->
                            runCatching { snapshotJsonAdapter.fromJson(row.json) }
                                .getOrNull()
                                ?.takeIf { !it.isEmpty }
                        }
                    return@withContext stale
                }

                MdbListWatchedSnapshot(
                    movieKeys = movieKeys,
                    startedShowKeys = startedShowKeys,
                    episodeKeys = episodeKeys,
                    showIdAliases = showIdAliases
                )
            }.getOrNull()
            }

            // A budget block is served here, and only here: the snapshot the
            // caller gets is the one already in hand (or nothing), and the
            // block's timestamp is stamped so the next calls short-circuit
            // instead of re-entering the download that just failed.
            if (blockedByLocalBudget) {
                val now = System.currentTimeMillis()
                budgetBlockedAt = now
                budgetBlockedKey = apiKey
                // The generation check is not consulted on this path because
                // nothing is written back: an invalidate that landed while
                // the fetch was in flight has already nulled (or re-keyed)
                // the cache, so this reads empty and the invalidation stands.
                val stale = cachedSnapshot?.takeIf { cachedSnapshotKey == apiKey }
                lastWatchedSnapshotStale = true
                // Do not re-stamp the stale copy as fresh (F1.5): the block
                // stamp above already short-circuits retries for its window.
                return@withLock stale
            }

            // Only cache successful non-empty fetches: an empty result from
            // a transient API failure must not blank the badges for 5 min. And
            // never write back over an invalidate that landed mid-fetch
            // (LS-P2-14).
            if (result != null && !result.isEmpty && generationAtStart == snapshotGeneration) {
                cachedSnapshot = result
                cachedSnapshotAt = System.currentTimeMillis()
                cachedSnapshotKey = apiKey
                val key = snapshotDiskKey(apiKey)
                val at = cachedSnapshotAt
                withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        jsonCacheDao?.upsert(
                            TmdbJsonCacheEntity(
                                key = key,
                                json = snapshotJsonAdapter.toJson(result),
                                updatedAt = at
                            )
                        )
                    }
                }
            }
            result
        }
    }

    /**
     * The account's watched episodes for one show, by whichever of [showKeys]
     * the snapshot knows it - the MDBList counterpart of Simkl's
     * `getWatchedEpisodesForShowByImdb`, which is what lets a tracker's watched
     * history count as watched state at all.
     *
     * Reads the same cached snapshot the badges use, so this normally costs a
     * map lookup. NULL when the snapshot could not be obtained (no key, offline
     * with nothing cached, the day's request budget spent with nothing cached):
     * the caller must read that as "no evidence", never as "nothing watched".
     * An EMPTY set means a snapshot WAS obtained and the tracker has no episode
     * of this show on record - a genuine answer (spec 2026-11-23, F1).
     */
    suspend fun watchedEpisodesForShow(
        context: Context,
        showKeys: List<String>
    ): Set<Pair<Int, Int>>? {
        if (showKeys.isEmpty()) return emptySet()

        val snapshot = readWatchedSnapshot(context) ?: return null
        if (snapshot.isEmpty) return emptySet()

        return watchedEpisodeIndexFor(snapshot).watchedEpisodesFor(showKeys)
    }

    /**
     * [watchedEpisodesForShow] against the snapshot ALREADY IN MEMORY, or null
     * when none is loaded (spec 2026-11-27, CW load F5g).
     *
     * The ordinary read falls through to the disk blob and then to a paged
     * download of the account's whole watched history, and a cold start pays
     * all of it on the caller's clock. The Continue Watching row must not: a
     * cold snapshot is "no answer yet" - the preload records it as no evidence
     * and the badge/arrival legs warm the cache through their own reads. This
     * path does no I/O and no parse, only a lookup in the index it caches per
     * snapshot object.
     */
    fun watchedEpisodesForShowCachedOnly(
        context: Context,
        showKeys: List<String>
    ): Set<Pair<Int, Int>>? {
        if (showKeys.isEmpty()) return emptySet()

        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return null

        val snapshot =
            cachedSnapshot?.takeIf { cachedSnapshotKey == apiKey }
                ?: return null
        if (snapshot.isEmpty) return emptySet()

        return watchedEpisodeIndexFor(snapshot).watchedEpisodesFor(showKeys)
    }

    /**
     * The snapshot's watched episodes indexed by show key, rebuilt only when
     * the snapshot OBJECT changes (every producer of a new snapshot replaces
     * it, and every invalidation nulls it - see [invalidateWatchedSnapshot]),
     * so this cannot go stale behind the blob it describes.
     */
    private fun watchedEpisodeIndexFor(
        snapshot: MdbListWatchedSnapshot
    ): Map<String, Set<Pair<Int, Int>>> =
        synchronized(watchedEpisodeIndexLock) {
            val indexed = watchedEpisodeIndex

            if (indexed != null && watchedEpisodeIndexSource === snapshot) {
                indexed
            } else {
                mdbListWatchedEpisodesByShow(snapshot.episodeKeys)
                    .also { built ->
                        watchedEpisodeIndex = built
                        watchedEpisodeIndexSource = snapshot
                    }
            }
        }

    private val watchedEpisodeIndexLock = Any()

    private var watchedEpisodeIndex:
        Map<String, Set<Pair<Int, Int>>>? = null

    private var watchedEpisodeIndexSource:
        MdbListWatchedSnapshot? = null

    /**
     * Drops the cached watched snapshot AND the cached paused-session list so
     * the next read re-downloads both. Called after every successful
     * scrobble/mark/unmark, keeping badges and Continue Watching honest
     * without a TTL shorter than the network cost justifies.
     */
    fun invalidateWatchedSnapshot() {
        // Retire any fetch already in flight: it holds a pre-invalidation view
        // of the account and must not cache it back (LS-P2-14).
        snapshotGeneration += 1
        dropSnapshotCache()
        // Both blobs describe the WHOLE account, so a mark/unmark can move a
        // title between them: the 99%-watched leftover that just became
        // completed has to leave the paused-session list with it, otherwise
        // the card lingers on Continue Watching for the rest of the TTL.
        dropPlaybackCache()
    }

    /** Nulls the snapshot and deletes its disk row, for a genuinely unknown one. */
    private fun dropSnapshotCache() {
        val key = cachedSnapshotKey
        cachedSnapshot = null
        cachedSnapshotAt = 0L
        cachedSnapshotKey = ""
        if (key.isBlank()) return
        val diskKey = snapshotDiskKey(key)
        sessionScope.launch {
            runCatchingCancellable { jsonCacheDao?.deleteByKeys(listOf(diskKey)) }
        }
    }

    /** Same for the paused sessions; the watched snapshot keeps its copy. */
    private fun dropPlaybackCache() {
        val key = cachedPlaybackKey
        cachedPlayback = null
        cachedPlaybackAt = 0L
        cachedPlaybackKey = ""
        if (key.isBlank()) return
        val diskKey = playbackDiskKey(key)
        sessionScope.launch {
            runCatchingCancellable { jsonCacheDao?.deleteByKeys(listOf(diskKey)) }
        }
    }

    /**
     * Applies one accepted write's exact effect to the cached snapshot, in
     * memory AND on disk, instead of deleting it and re-downloading the whole
     * history (see [MdbListSnapshotWrite]).
     *
     * The write knows its ids, so the copy already in hand is edited and its
     * TTL restarted: the keys that did NOT move keep the age they had, which is
     * the point - only a title the viewer just touched is known to have changed.
     *
     * A fetch in flight started before this write holds the pre-write account,
     * so the generation is bumped exactly as a full invalidation bumps it
     * (LS-P2-14): the write-back gate there must refuse it.
     *
     * When there is no snapshot in hand for this key, there is nothing to edit -
     * but a disk row from an earlier session would still answer with the
     * pre-write blob for up to six hours, so it is dropped instead. The next read
     * downloads once, which is what it would have done regardless.
     */
    private fun applySnapshotWrite(apiKey: String, write: MdbListSnapshotWrite) {
        // The paused-session list describes the same account, so every one of
        // these writes drops it whole - it is ONE request on a 15-minute TTL,
        // not a paginated history, and a completion genuinely moves the title
        // out of it.
        dropPlaybackCache()
        if (write.isEmpty) return
        snapshotGeneration += 1
        // Read-modify-write under a short lock so two writes landing together
        // cannot lose one of the deltas. No suspension inside it.
        val patched = synchronized(snapshotWriteLock) {
            val base = cachedSnapshot?.takeIf { cachedSnapshotKey == apiKey }
            if (base == null) return@synchronized null
            val updated = write.applyTo(base)
            val at = System.currentTimeMillis()
            // A NEW object, not a mutated one: the watched-episode index is
            // built per snapshot instance and must rebuild (see
            // watchedEpisodeIndexFor).
            cachedSnapshot = updated
            cachedSnapshotAt = at
            cachedSnapshotKey = apiKey
            updated to at
        }
        if (patched == null) {
            val diskKey = snapshotDiskKey(apiKey)
            sessionScope.launch {
                runCatchingCancellable { jsonCacheDao?.deleteByKeys(listOf(diskKey)) }
            }
            return
        }
        val (updated, at) = patched
        val diskKey = snapshotDiskKey(apiKey)
        val json = snapshotJsonAdapter.toJson(updated)
        sessionScope.launch {
            runCatchingCancellable {
                jsonCacheDao?.upsert(
                    TmdbJsonCacheEntity(key = diskKey, json = json, updatedAt = at)
                )
            }
        }
    }

    /**
     * The profile switch's own drop: MEMORY ONLY.
     *
     * A switch used to delete the outgoing profile's disk rows with
     * [clearTransientCaches], so switching back inside the six-hour disk window
     * re-downloaded the whole watched history even though the row was still
     * valid for that profile. The isolation the switch needs does not come from
     * the delete: the memory cache is key-stamped ([cachedSnapshotKey],
     * [cachedPlaybackKey]) and the disk rows are per-key
     * ([snapshotDiskKey], [playbackDiskKey]), so the incoming profile can never
     * be served the outgoing one's data. What is left is staleness on return,
     * bounded by the same six-hour window a cold start already accepts.
     */
    fun clearTransientMemory() {
        snapshotGeneration += 1
        cachedSnapshot = null
        cachedSnapshotAt = 0L
        cachedSnapshotKey = ""
        cachedPlayback = null
        cachedPlaybackAt = 0L
        cachedPlaybackKey = ""
    }

    /**
     * Profile-switch isolation, the FULL drop: MDBList auth is per-PROFILE
     * (scoped prefs), so every process-wide snapshot here can belong to a
     * different account once the user switches. [invalidateWatchedSnapshot] is
     * the single drop point for both blobs, so this is an alias with the
     * switch-time name.
     *
     * A routine switch calls [clearTransientMemory] instead, which keeps the
     * per-key disk rows; this one is for a caller that must not leave anything
     * behind for the profile being left.
     */
    fun clearTransientCaches() {
        invalidateWatchedSnapshot()
    }

    // ------------------------------------------------------------------
    // Lists + Watchlist section — Library tab reads and writes.
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // List reads, cached
    //
    // A pinned rail re-reads its list on EVERY Home entry, and the client had
    // no cache for the account's own lists at all: the public directories have
    // had one for a while, the lists a viewer pins to Home did not. A list under
    // 1,000 items is one request per load, a larger one is one per page
    // ([walkListItems], limit 1000) - daily, per device, out of a 1,000/day key
    // three devices share. The entries are invalidated by the writes that move
    // them (add/remove/create/rename/delete), so a change the viewer just made
    // shows at once and only a change made on ANOTHER device waits out the TTL.
    // ------------------------------------------------------------------
    private val listItemsCache = MdbListReadCache<List<MdbListEntry>>(LIST_ITEMS_TTL_MS)
    private val watchlistCache = MdbListReadCache<List<MdbListEntry>>(LIST_ITEMS_TTL_MS)
    private val userListsCache = MdbListReadCache<List<MdbListUserList>>(LIST_ITEMS_TTL_MS)

    /**
     * A cache key carrying the KEY's TAG, never the key: this object is
     * process-wide and its entries would otherwise be a place the secret lives.
     */
    private fun listItemsCacheKey(apiKey: String, listId: Int) =
        "${keyTag(apiKey)}:list:$listId"

    private fun watchlistCacheKey(apiKey: String) = "${keyTag(apiKey)}:watchlist"

    private fun userListsCacheKey(apiKey: String) = "${keyTag(apiKey)}:lists"

    /**
     * The day's spend in one line for COPY DIAGNOSTICS (see
     * [mdbListBudgetLine] for the format and why no key material appears).
     *
     * Reads the SAME per-key record the interceptor enforces - the in-memory
     * bucket, rolled over against the persisted counter by [ensureBudget] - so
     * the line cannot describe a spend the interceptor does not see.
     */
    fun localBudgetLine(context: Context): String {
        val key = apiKey(context)
        if (key.isBlank()) return "mdblist: not configured"
        // F0: the same bucket the interceptor counts into. Reading the bare
        // keyTag here is what printed `budget=0/1000` all day while 900 of the
        // allowance was already spent.
        val (tag, budget) = budgetBucket(keyTag(key))
        ensureBudget(budget, tag)
        val today = utcDay(System.currentTimeMillis())
        val prefs = budgetPrefs(context)
        // This device's OWN count, kept beside the bucket's effective one:
        // `budget.count` is own PLUS the siblings' spend (see ensureBudget), so
        // one number could not say which part of it this device spent.
        val own =
            if (prefs.getString(budgetDayKey(tag), "") == today) {
                prefs.getInt(budgetCountKey(tag), 0).coerceAtLeast(0)
            } else {
                0
            }
        return mdbListBudgetLine(
            count = budget.count.get(),
            ownCount = own,
            siblingCount = siblingSpend(context, profileOfTag(tag), today),
            limitedUntilMs = budget.limitedUntilMs,
            nowMs = System.currentTimeMillis(),
            use24Hour = AppPreferences.getUse24HourClock(context)
        )
    }

    /** Shared GET returning a parsed body string, or null when not 2xx. */
    private suspend fun getString(url: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(url).get().build())
                    .execute()
                    .use { response ->
                        if (!response.isSuccessful) {
                            Log.w(
                                TAG,
                                "GET ${url.substringBefore('?')} " +
                                    "failed code=${response.code}"
                            )
                            null
                        } else {
                            response.body?.string()
                        }
                    }
            }.getOrNull()
        }

    /**
     * MDBList's list/watchlist items carry the artwork as `poster`, but the
     * field is not always an absolute URL: some payloads hand back a bare
     * TMDB path ("\/abc.jpg") and others name the key `poster_url` /
     * `poster_path`. A relative value loaded verbatim by the poster grid is
     * exactly the "MDBList rows have no poster" symptom, so normalize to an
     * absolute image URL (prefixed with TMDB's w500 base) and treat the
     * literal "null" string as absent.
     */
    private fun normalizePosterUrl(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", true) }
            ?: return null
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        val path = if (value.startsWith("/")) value else "/$value"
        return "https://image.tmdb.org/t/p/w500$path"
    }

    private fun entryFromJson(obj: JSONObject, fallbackType: String): MdbListEntry? {
        val ids = obj.optJSONObject("ids")
        val imdbId = ids?.optString("imdb")?.takeIf { it.startsWith("tt") }
            ?: obj.optString("imdb_id", "").takeIf { it.startsWith("tt") }
        val tmdbId = ids?.optInt("tmdb", -1)?.takeIf { it > 0 }
            ?: obj.optInt("tmdb_id", -1).takeIf { it > 0 }
        val mediatype = obj.optString("mediatype", fallbackType)
        // A row with NEITHER id cannot be opened or enriched, and every such row
        // collapsed onto one "movie:-:-" key - distinct titles merged into a
        // single phantom "Untitled" row and each open spent a lookup on it (see
        // LS-P2-10). Local library rows are dropped the same way.
        if (imdbId == null && tmdbId == null) return null
        return MdbListEntry(
            title = obj.optString("title", "").ifBlank {
                obj.optString("name", "").ifBlank { null }
            },
            mediaType = if (mediatype.equals("show", true) || mediatype.equals("series", true)) {
                "series"
            } else {
                "movie"
            },
            year = obj.optInt("release_year", -1).takeIf { it > 0 }
                ?: obj.optInt("year", -1).takeIf { it > 0 },
            poster = normalizePosterUrl(
                obj.optString("poster", "").ifBlank {
                    obj.optString("poster_url", "").ifBlank {
                        obj.optString("poster_path", "")
                    }
                }
            ),
            imdbId = imdbId,
            tmdbId = tmdbId
        )
    }

    /**
     * GET /lists/user — the authenticated user's personal lists.
     */
    suspend fun getUserLists(context: Context): List<MdbListUserList> =
        getUserListsOrNull(context).orEmpty()

    /**
     * GET /lists/user, where a FAILED read is null and "no lists" is empty.
     *
     * [getUserLists] flattens the two together, which is right when the answer
     * is only drawn. It is wrong for a caller that reads an EMPTY answer as
     * "these lists are gone": MDBList's rail and Home pins are reconciled
     * against what the service still has (see LibraryHomeRailReconcile), and an
     * offline start or a 429 that came back as an empty list would delete a
     * rail for a list that still exists. A blank key is still an empty list -
     * that is a profile without MDBList, not a failure.
     */
    suspend fun getUserListsOrNull(context: Context): List<MdbListUserList>? {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return emptyList()
        val cacheKey = userListsCacheKey(apiKey)
        userListsCache.get(cacheKey)?.let { return it }
        val body = getString("$BASE/lists/user?apikey=$apiKey") ?: return null
        val lists = runCatching {
            val arr = JSONArray(body)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optInt("id", -1)
                if (id <= 0) return@mapNotNull null
                MdbListUserList(
                    id = id,
                    name = obj.optString("name", "").ifBlank { "List $id" },
                    itemCount = obj.optInt("items", 0)
                )
            }
        // An unparseable body is not an answer about which lists exist.
        }.getOrNull()
        // Same rule as [getListItems]: only an ANSWER is cached. A failure here
        // must stay a null, or the reconcile reads it as "every list is gone".
        if (lists != null) userListsCache.put(cacheKey, lists)
        return lists
    }

    /**
     * GET /lists/{id}/items — titles in one personal list. Cursor
     * pagination is followed so large lists aren't truncated.
     *
     * NULL means the walk did not finish (a page failed, a body did not parse,
     * or the page guard was hit with more cursor left) - deliberately not "the
     * pages gathered so far". A partial list used to be returned as the
     * complete one and rendered as such; the watched-snapshot walk in this same
     * file already serves stale-or-nothing for the same reason.
     */
    suspend fun getListItems(
        context: Context,
        listId: Int
    ): List<MdbListEntry>? {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return emptyList()
        val cacheKey = listItemsCacheKey(apiKey, listId)
        listItemsCache.get(cacheKey)?.let { return it }
        val walked = walkListItems(apiKey) { cursor ->
            buildString {
                append("$BASE/lists/$listId/items?apikey=$apiKey&limit=1000")
                if (!cursor.isNullOrBlank()) {
                    append("&cursor=")
                    append(java.net.URLEncoder.encode(cursor, "UTF-8"))
                }
            }
        }
        // An UNFINISHED walk is not cached: null has to keep reaching the
        // reconcile as "no answer", never as an empty list.
        if (walked != null) listItemsCache.put(cacheKey, walked)
        return walked
    }

    /**
     * One list's items, following the cursor to the end.
     *
     * Shared by a personal list, a given public list and an official list,
     * because all three answer the same body (`items` / `movies` / `shows`
     * plus `pagination.next_cursor`) and only the URL differs. NULL means the
     * walk did not finish - a page failed, a body did not parse, or the guard
     * was hit with more cursor left - deliberately not "the pages so far".
     */
    private suspend fun walkListItems(
        apiKey: String,
        urlFor: (String?) -> String
    ): List<MdbListEntry>? {
        val out = mutableListOf<MdbListEntry>()
        var cursor: String? = null
        var guard = 0
        do {
            val body = getString(urlFor(cursor)) ?: return null
            val parsed = runCatching {
                val root = JSONObject(body)
                cursor = root.optJSONObject("pagination")
                    ?.optString("next_cursor")
                    ?.takeIf { it.isNotBlank() }

                fun collect(key: String, fallbackType: String) {
                    root.optJSONArray(key)?.let { arr ->
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let {
                                entryFromJson(it, fallbackType)?.let(out::add)
                            }
                        }
                    }
                }
                // List items can arrive combined or split by mediatype.
                collect("items", "movie")
                collect("movies", "movie")
                collect("shows", "series")
            }
            if (parsed.isFailure) return null
            guard += 1
        } while (!cursor.isNullOrBlank() && guard < 30)
        // More pages still indicated: the guard stopped the walk, so this is
        // not the whole list.
        if (!cursor.isNullOrBlank()) return null
        // The combined and split arrays can carry the same title, which used to
        // render it twice in the list.
        return out.distinctBy { entryIdentity(it) }
    }

    /** One title's identity across the response's different shapes. */
    private fun entryIdentity(entry: MdbListEntry): String {
        val id = entry.imdbId?.takeIf { it.isNotBlank() }
            ?: entry.tmdbId?.toString()
            ?: entry.title.orEmpty()
        return entry.mediaType + "\u0001" + id
    }

    /**
     * POST /lists/{id}/items/add — add movies/shows (by imdb/tmdb ids)
     * to one personal list in a single call.
     */
    suspend fun addToList(
        context: Context,
        listId: Int,
        entries: List<MdbListEntry>
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || entries.isEmpty()) return false
        val (movies, shows) = entriesPayload(entries)
        val payload = JSONObject()
        if (movies.length() > 0) payload.put("movies", movies)
        if (shows.length() > 0) payload.put("shows", shows)
        if (payload.length() == 0) return false
        return postSync(
            apiKey,
            "$BASE/lists/$listId/items/add?apikey=$apiKey",
            payload,
            validateAddResult = true
        ) {
            // The change the viewer just made shows at once: this list's read
            // is dropped, every other list keeps its cached one.
            listItemsCache.invalidate(listItemsCacheKey(apiKey, listId))
        }
    }

    /** POST /lists/{id}/items/remove — remove entries from a list. */
    suspend fun removeFromList(
        context: Context,
        listId: Int,
        entries: List<MdbListEntry>
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || entries.isEmpty()) return false
        val (movies, shows) = entriesPayload(entries)
        val payload = JSONObject()
        if (movies.length() > 0) payload.put("movies", movies)
        if (shows.length() > 0) payload.put("shows", shows)
        if (payload.length() == 0) return false
        return postSync(
            apiKey,
            "$BASE/lists/$listId/items/remove?apikey=$apiKey",
            payload
        ) {
            listItemsCache.invalidate(listItemsCacheKey(apiKey, listId))
        }
    }

    /** POST /lists/user/add — create a new personal list. */
    suspend fun createList(
        context: Context,
        name: String
    ): MdbListUserList? {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return null
        val payload = JSONObject().put("name", name)
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/lists/user/add?apikey=$apiKey")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    // A user-initiated create is a WRITE: it must draw on the
                    // write ceiling, not the smaller read budget, or an spent
                    // read budget silently downgrades it to a local list
                    // (see LS-P2-13).
                    .tag(WRITE_TAG)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "lists/user/add failed code=${response.code}")
                        return@use null
                    }
                    val root = JSONObject(response.body?.string().orEmpty())
                    val id = root.optInt("id", -1)
                    val created = if (id <= 0) null
                    else MdbListUserList(
                        id = id,
                        name = root.optString("name", name),
                        itemCount = 0
                    )
                    // The account's list SET moved. The new list has no items
                    // entry to drop - nothing could have read it yet.
                    if (created != null) userListsCache.invalidate(userListsCacheKey(apiKey))
                    created
                }
            }.getOrNull()
        }
    }

    /**
     * PUT /lists/{id} — renames one of the account's own static lists.
     *
     * The body carries the name alone: the same endpoint also takes `private`,
     * and a rename must not flip a list's visibility, so it is left out (absent
     * means "keep"). MDBList only edits static, owned lists - a dynamic, feed,
     * official or external list is refused by the server, and that refusal is
     * this function's false, not a silent success.
     *
     * The response's own `success` flag is checked as well as the status code:
     * a 200 whose body says the update did not apply would otherwise repaint
     * the rail with a name the account does not have.
     */
    suspend fun renameList(
        context: Context,
        listId: Int,
        name: String
    ): Boolean {
        val trimmed = name.trim()
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || listId <= 0 || trimmed.isEmpty()) return false
        val payload = JSONObject().put("name", trimmed)
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/lists/$listId?apikey=$apiKey")
                    .put(payload.toString().toRequestBody("application/json".toMediaType()))
                    // A rename is a WRITE and draws on the write ceiling, the
                    // same rule the create follows (see createList).
                    .tag(WRITE_TAG)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "lists/$listId update failed code=${response.code}")
                        return@use false
                    }
                    val root = runCatching {
                        JSONObject(response.body?.string().orEmpty())
                    }.getOrNull()
                    // An unreadable body is taken at the status code's word.
                    val ok = root?.optBoolean("success", true) ?: true
                    // The name lives in the list SET, not in that list's items.
                    if (ok) userListsCache.invalidate(userListsCacheKey(apiKey))
                    ok
                }
            }.getOrDefault(false)
        }
    }

    /**
     * DELETE /lists/{id} — deletes one of the account's own static lists.
     *
     * This is the remote half of the Library rail's delete. MDBList has no undo
     * endpoint in its contract, so a true here means the list is gone from the
     * account; a refusal (a list that is not the viewer's, a dynamic or official
     * list) is false and the rail keeps the row.
     */
    suspend fun deleteList(
        context: Context,
        listId: Int
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || listId <= 0) return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/lists/$listId?apikey=$apiKey")
                    .delete()
                    .tag(WRITE_TAG)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "lists/$listId delete failed code=${response.code}")
                        return@use false
                    }
                    val root = runCatching {
                        JSONObject(response.body?.string().orEmpty())
                    }.getOrNull()
                    val ok = root?.optBoolean("success", true) ?: true
                    // Both entries name a list that no longer exists: the SET
                    // loses its row, and its items read (pinned as a Home rail)
                    // is dropped rather than served for another TTL.
                    if (ok) {
                        userListsCache.invalidate(userListsCacheKey(apiKey))
                        listItemsCache.invalidate(listItemsCacheKey(apiKey, listId))
                    }
                    ok
                }
            }.getOrDefault(false)
        }
    }

    /**
     * GET /watchlist/items — the account's MDBList watchlist, following the
     * pagination cursor exactly as [getListItems] does. The old single
     * `limit=1000` request silently truncated a watchlist longer than that
     * (LS-P2-11).
     *
     * NULL on an unfinished walk, exactly like [getListItems].
     */
    suspend fun getWatchlist(context: Context): List<MdbListEntry>? {
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return emptyList()
        val cacheKey = watchlistCacheKey(apiKey)
        watchlistCache.get(cacheKey)?.let { return it }

        val out = mutableListOf<MdbListEntry>()
        var cursor: String? = null
        var guard = 0
        do {
            val url = buildString {
                append("$BASE/watchlist/items?apikey=$apiKey&limit=1000")
                if (!cursor.isNullOrBlank()) {
                    append("&cursor=")
                    append(java.net.URLEncoder.encode(cursor, "UTF-8"))
                }
            }
            val body = getString(url) ?: return null
            val parsed = runCatching {
                val root = JSONObject(body)
                cursor = root.optJSONObject("pagination")
                    ?.optString("next_cursor")
                    ?.takeIf { it.isNotBlank() }

                fun collect(key: String, fallbackType: String) {
                    root.optJSONArray(key)?.let { arr ->
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let {
                                entryFromJson(it, fallbackType)?.let(out::add)
                            }
                        }
                    }
                }
                collect("movies", "movie")
                collect("shows", "series")
                // Some responses carry both kinds under a combined "items".
                collect("items", "movie")
            }
            if (parsed.isFailure) return null
            guard += 1
        } while (!cursor.isNullOrBlank() && guard < 30)
        if (!cursor.isNullOrBlank()) return null
        val entries = out.distinctBy { entryIdentity(it) }
        // Only a finished walk is an answer (see [getListItems]).
        watchlistCache.put(cacheKey, entries)
        return entries
    }

    /** POST /watchlist/items/add — add to the MDBList watchlist. */
    suspend fun addToWatchlist(
        context: Context,
        entries: List<MdbListEntry>
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || entries.isEmpty()) return false
        val (movies, shows) = entriesPayload(entries)
        val payload = JSONObject()
        if (movies.length() > 0) payload.put("movies", movies)
        if (shows.length() > 0) payload.put("shows", shows)
        if (payload.length() == 0) return false
        return postSync(
            apiKey,
            "$BASE/watchlist/items/add?apikey=$apiKey",
            payload,
            validateAddResult = true
        ) {
            watchlistCache.invalidate(watchlistCacheKey(apiKey))
        }
    }

    /** POST /watchlist/items/remove — remove from the watchlist. */
    suspend fun removeFromWatchlist(
        context: Context,
        entries: List<MdbListEntry>
    ): Boolean {
        val apiKey = apiKey(context)
        if (apiKey.isBlank() || entries.isEmpty()) return false
        val (movies, shows) = entriesPayload(entries)
        val payload = JSONObject()
        if (movies.length() > 0) payload.put("movies", movies)
        if (shows.length() > 0) payload.put("shows", shows)
        if (payload.length() == 0) return false
        return postSync(
            apiKey,
            "$BASE/watchlist/items/remove?apikey=$apiKey",
            payload
        ) {
            watchlistCache.invalidate(watchlistCacheKey(apiKey))
        }
    }

    /** Builds {movies:[{ids:{...}}],shows:[...]} from library entries. */
    private fun entriesPayload(
        entries: List<MdbListEntry>
    ): Pair<JSONArray, JSONArray> {
        val movies = JSONArray()
        val shows = JSONArray()
        entries.forEach { entry ->
            val ids = JSONObject()
            if (!entry.imdbId.isNullOrBlank()) ids.put("imdb", entry.imdbId)
            if (entry.tmdbId != null && entry.tmdbId > 0) ids.put("tmdb", entry.tmdbId)
            if (ids.length() == 0) return@forEach
            if (entry.mediaType.equals("series", true)) {
                shows.put(JSONObject().put("ids", ids))
            } else {
                movies.put(JSONObject().put("ids", ids))
            }
        }
        return movies to shows
    }

    /**
     * Records the imdb ↔ tmdb pairing [ids] carries, keyed by the `tmdb:` form.
     *
     * Only an entry that names BOTH ids has a pairing to record; one that names
     * one of them says nothing about the other. First pair wins on a conflict:
     * two entries naming one `tmdb:` id with different `tt` ids cannot both be
     * right, and the leg's sorted iteration makes the winner stable.
     */
    private fun addShowAlias(
        ids: JSONObject,
        into: MutableMap<String, String>
    ) {
        val imdb = ids.optString("imdb").takeIf { it.startsWith("tt") } ?: return
        val tmdb = ids.optInt("tmdb", -1).takeIf { it > 0 } ?: return
        into.putIfAbsent("tmdb:$tmdb", imdb)
    }

    /** Adds "tt123" and "tmdb:456" forms for [ids], optionally suffixed. */
    private fun addKey(
        ids: JSONObject,
        into: MutableSet<String>,
        suffix: String = ""
    ) {
        ids.optString("imdb").takeIf { it.startsWith("tt") }
            ?.let { into.add(it + suffix) }
        ids.optInt("tmdb", -1).takeIf { it > 0 }
            ?.let { into.add("tmdb:$it" + suffix) }
    }

    // ------------------------------------------------------------------
    // Public list browsing (Settings → MDBList → Browse public lists)
    //
    // The browse half only. A saved list is a LIKED list, which Library reads
    // beside the account's own lists, so it reaches Home only by the viewer
    // pinning its Library row. No Home rail is created here.
    //
    // Quota is part of the design, not an afterthought: every one of these calls
    // spends the account's daily allowance, so directories are cached, search
    // fires only on a submitted query, and a spent allowance is a distinct
    // answer ([PublicListsAnswer.Blocked]) rather than a retryable failure.
    // ------------------------------------------------------------------

    /** One directory's last read, for the screen to paint while it refetches. */
    private data class CachedPublicLists(
        val cards: List<PublicListCard>,
        val atMs: Long
    )

    private val publicListCache =
        java.util.concurrent.ConcurrentHashMap<String, CachedPublicLists>()

    /** @see com.kennyb1201.kbstream.data.trakt.TraktRepository.cachedPublicLists */
    fun cachedPublicLists(
        context: Context,
        directory: PublicListDirectory,
        allowStale: Boolean = false
    ): List<PublicListCard>? {
        if (!isConfigured(context)) return null
        val entry = publicListCache[publicCacheKey(context, directory.wire)] ?: return null
        if (!allowStale && System.currentTimeMillis() - entry.atMs > PUBLIC_LISTS_TTL_MS) {
            return null
        }
        return entry.cards
    }

    /** A cache key that carries the API key's tag: keys are per profile. */
    private fun publicCacheKey(context: Context, tag: String): String =
        "public:$tag:${keyTag(apiKey(context))}"

    /**
     * One directory: Top, Curated or Official.
     *
     * The three answer a bare array of list objects (official lists carry the
     * same `id`/`name`/`items` fields plus a `slug`), so one parser serves all
     * three. Stale-while-revalidate, like the Trakt leg: a fresh cache answers
     * without spending a request, and a failure leaves the painted directory in
     * place.
     */
    suspend fun publicLists(
        context: Context,
        directory: PublicListDirectory,
        force: Boolean = false
    ): PublicListsAnswer<List<PublicListCard>> {
        if (!isConfigured(context)) return PublicListsAnswer.NotConnected
        if (!force) cachedPublicLists(context, directory)?.let { return PublicListsAnswer.Loaded(it) }
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return PublicListsAnswer.NotConnected
        val url = when (directory) {
            PublicListDirectory.MDBLIST_TOP ->
                "$BASE/lists/top?apikey=$apiKey&limit=$PUBLIC_LIST_LIMIT"

            PublicListDirectory.MDBLIST_CURATED ->
                "$BASE/lists/curated?apikey=$apiKey&limit=$PUBLIC_LIST_LIMIT"

            PublicListDirectory.MDBLIST_OFFICIAL -> "$BASE/lists/official?apikey=$apiKey"

            else -> return PublicListsAnswer.Failed("vendor")
        }
        val result = getBody(url)
        failureOf(result)?.let { return it }
        val official = directory == PublicListDirectory.MDBLIST_OFFICIAL
        val cards = runCatching {
            val arr = JSONArray(result.body.orEmpty())
            (0 until arr.length()).mapNotNull { index ->
                arr.optJSONObject(index)?.let { publicCardFromJson(it, official) }
            }
        }.getOrElse { return PublicListsAnswer.Failed("parse") }
        publicListCache[publicCacheKey(context, directory.wire)] =
            CachedPublicLists(cards, System.currentTimeMillis())
        return PublicListsAnswer.Loaded(cards)
    }

    /**
     * A search over public list NAMES (`GET /lists/search?query=`).
     *
     * Never cached: a new query is a new question, and each one is a request the
     * allowance pays for - which is why the screen only calls this on a submit.
     */
    suspend fun searchPublicLists(
        context: Context,
        query: String
    ): PublicListsAnswer<List<PublicListCard>> {
        if (!isConfigured(context)) return PublicListsAnswer.NotConnected
        val trimmed = query.trim()
        if (!PublicListRules.searchEnabled(trimmed)) {
            return PublicListsAnswer.Loaded(emptyList())
        }
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return PublicListsAnswer.NotConnected
        val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
        val result = getBody(
            "$BASE/lists/search?apikey=$apiKey&query=$encoded&limit=$PUBLIC_LIST_LIMIT"
        )
        failureOf(result)?.let { return it }
        val cards = runCatching {
            val arr = JSONArray(result.body.orEmpty())
            (0 until arr.length()).mapNotNull { index ->
                arr.optJSONObject(index)?.let { publicCardFromJson(it, official = false) }
            }
        }.getOrElse { return PublicListsAnswer.Failed("parse") }
        return PublicListsAnswer.Loaded(cards)
    }

    /**
     * The account's liked lists - the save leg's read, and what Library draws
     * beside the account's own lists.
     *
     * The body is `{lists: [...], pagination: {...}}` (not the bare array the
     * directories return), so the two parsers stay separate.
     */
    suspend fun likedPublicLists(context: Context): PublicListsAnswer<List<PublicListCard>> {
        if (!isConfigured(context)) return PublicListsAnswer.NotConnected
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return PublicListsAnswer.NotConnected
        val result = getBody("$BASE/lists/liked?apikey=$apiKey&limit=$PUBLIC_LIST_LIMIT")
        failureOf(result)?.let { return it }
        val cards = runCatching {
            val text = result.body.orEmpty().trim()
            val arr = if (text.startsWith("[")) {
                JSONArray(text)
            } else {
                JSONObject(text).optJSONArray("lists") ?: JSONArray()
            }
            (0 until arr.length()).mapNotNull { index ->
                arr.optJSONObject(index)?.let { row ->
                    // `liked` is MDBList's own flag, so it is set here rather than
                    // assumed: this read IS the liked set.
                    publicCardFromJson(row, official = false)?.copy(liked = true)
                }
            }
        }.getOrElse { return PublicListsAnswer.Failed("parse") }
        return PublicListsAnswer.Loaded(cards)
    }

    /**
     * Saves a public list by LIKING it (spec F4's primary leg, confirmed by
     * MDBList's API definition: `PUT /lists/{listid}/like` sets the liked state,
     * `DELETE` clears it, and the 403 body names `liked_list_limit_reached` when
     * the account is at its tier's cap).
     */
    suspend fun likePublicList(
        context: Context,
        card: PublicListCard
    ): PublicListSaveOutcome {
        if (!isConfigured(context)) return PublicListSaveOutcome.NotConnected
        if (card.liked == true) return PublicListSaveOutcome.AlreadySaved
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return PublicListSaveOutcome.NotConnected
        val id = card.ref.toIntOrNull() ?: return PublicListSaveOutcome.Failed("ref")
        return writeLikeState(
            url = "$BASE/lists/$id/like?apikey=$apiKey",
            liked = true,
            listId = id
        )
    }

    /** Removes a like - the Library rail's delete for a liked list. */
    suspend fun unlikePublicList(context: Context, card: PublicListCard): Boolean {
        if (!isConfigured(context)) return false
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return false
        val id = card.ref.toIntOrNull() ?: return false
        return writeLikeState(
            url = "$BASE/lists/$id/like?apikey=$apiKey",
            liked = false,
            listId = id
        ) == PublicListSaveOutcome.Saved
    }

    /**
     * The one write behind like and unlike.
     *
     * Tagged [WRITE_TAG] for the budget's sake: a save is a state change, so it
     * must draw on the write ceiling rather than being refused because the
     * smaller read budget is gone (the same rule the list creates follow).
     */
    private suspend fun writeLikeState(
        url: String,
        liked: Boolean,
        listId: Int
    ): PublicListSaveOutcome = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder().url(url).tag(WRITE_TAG)
            val request = if (liked) {
                builder.put("{}".toRequestBody("application/json".toMediaType())).build()
            } else {
                builder.delete().build()
            }
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    // The liked set changed, so every cached directory's `liked`
                    // flag is now a guess: drop them all rather than one.
                    publicListCache.clear()
                    PublicListSaveOutcome.Saved
                } else {
                    val body = response.body?.string().orEmpty()
                    val code = runCatching {
                        JSONObject(body).optString("code")
                    }.getOrNull()
                    Log.w(TAG, "lists/$listId like=$liked failed code=${response.code} ($code)")
                    when {
                        code == "liked_list_limit_reached" -> PublicListSaveOutcome.Refused(
                            PublicListRules.likedLimitText(PublicListVendor.MDBLIST)
                        )

                        isLocalBudgetBlock(response.code, response.message) ->
                            PublicListSaveOutcome.Refused(
                                PublicListRules.allowanceText(PublicListVendor.MDBLIST)
                            )

                        response.code == 403 -> PublicListSaveOutcome.Refused(
                            PublicListRules.failureText(PublicListVendor.MDBLIST, "403")
                        )

                        else -> PublicListSaveOutcome.Failed(response.code.toString())
                    }
                }
            }
        }.getOrElse { PublicListSaveOutcome.Failed("NETWORK") }
    }

    /**
     * One public list's titles, readable BEFORE it is saved: `/lists/{listid}/
     * items` reads any list id, and an official list's items are served under
     * its slug route instead.
     */
    suspend fun publicListTitles(
        context: Context,
        card: PublicListCard
    ): PublicListsAnswer<List<PublicListTitle>> {
        if (!isConfigured(context)) return PublicListsAnswer.NotConnected
        val apiKey = apiKey(context)
        if (apiKey.isBlank()) return PublicListsAnswer.NotConnected
        val entries: List<MdbListEntry>? = if (card.official && !card.officialSlug.isNullOrBlank()) {
            walkListItems(apiKey) { cursor ->
                buildString {
                    append("$BASE/lists/official/${card.officialSlug}/items")
                    append("?apikey=$apiKey&limit=1000")
                    if (!cursor.isNullOrBlank()) {
                        append("&cursor=")
                        append(java.net.URLEncoder.encode(cursor, "UTF-8"))
                    }
                }
            }
        } else {
            val id = card.ref.toIntOrNull() ?: return PublicListsAnswer.Failed("ref")
            getListItems(context, id)
        }
        if (entries == null) return PublicListsAnswer.Failed("NETWORK")
        return PublicListsAnswer.Loaded(
            entries.map { entry ->
                PublicListTitle(
                    tmdbId = entry.tmdbId?.takeIf { it > 0 },
                    imdbId = entry.imdbId?.takeIf { it.startsWith("tt") },
                    isMovie = !entry.mediaType.equals("series", true),
                    title = entry.title?.takeIf { it.isNotBlank() },
                    year = entry.year?.takeIf { it > 0 }
                )
            }
        )
    }

    /** Drops every cached directory (after this account's liked set changed). */
    fun invalidatePublicLists() {
        publicListCache.clear()
    }

    /**
     * One list object as the surface's card.
     *
     * `ListSerializerModel` and `OfficialList` share the fields this needs
     * (`id`, `name`, `user_name`, `description`, `items`), so one parser reads
     * both; `likes` and `slug` are the two that differ. A row with no usable id
     * is dropped - every later call is addressed by it.
     */
    private fun publicCardFromJson(obj: JSONObject, official: Boolean): PublicListCard? {
        val id = obj.optInt("id", -1)
        val name = obj.optString("name", "").trim()
        if (id <= 0 || name.isEmpty()) return null
        val owner = obj.optString("user_name", "")
            .takeIf { it.isNotBlank() && !it.equals("null", true) }
        val description = obj.optString("description", "")
            .takeIf { it.isNotBlank() && !it.equals("null", true) }
        val slug = obj.optString("slug", "").takeIf { it.isNotBlank() }
        return PublicListCard(
            vendor = PublicListVendor.MDBLIST,
            ref = id.toString(),
            name = name,
            owner = owner,
            description = description,
            itemCount = obj.optInt("items", 0).coerceAtLeast(0),
            likes = if (obj.has("likes") && !obj.isNull("likes")) {
                obj.optInt("likes", 0)
            } else {
                null
            },
            official = official,
            officialSlug = slug.takeIf { official },
            liked = if (obj.has("liked") && !obj.isNull("liked")) {
                obj.optBoolean("liked", false)
            } else {
                null
            }
        )
    }

    /** One GET with its status code, for the reads that must tell 429 from 500. */
    private class MdbBody(val body: String?, val code: Int, val message: String)

    private suspend fun getBody(url: String): MdbBody = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "GET ${url.substringBefore('?')} failed code=${response.code}")
                    MdbBody(null, response.code, response.message)
                } else {
                    MdbBody(response.body?.string(), response.code, response.message)
                }
            }
        }.getOrElse { error -> MdbBody(null, 0, error.message.orEmpty()) }
    }

    /**
     * A failed read as the surface's answer, or null when the body arrived.
     *
     * The local budget block is singled out: it is this app refusing to spend an
     * allowance that is gone, not a transient error, so it must not be retried
     * and it says so in words the viewer can act on.
     */
    private fun failureOf(result: MdbBody): PublicListsAnswer<Nothing>? {
        if (result.body != null) return null
        return if (isLocalBudgetBlock(result.code, result.message)) {
            PublicListsAnswer.Blocked(PublicListRules.allowanceText(PublicListVendor.MDBLIST))
        } else {
            PublicListsAnswer.Failed(if (result.code > 0) result.code.toString() else "NETWORK")
        }
    }
}
