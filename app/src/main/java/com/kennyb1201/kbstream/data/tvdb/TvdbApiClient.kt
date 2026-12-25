package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.reporting.TvdbTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * TheTVDB v4's read surface (spec 2026-11-13, F1).
 *
 * Three calls, all lazy: `POST /login`, `GET /series/{id}/extended` (the
 * series' own `seasonTypes`) and `GET /series/{id}/episodes/{seasonType}?page=N`
 * (one order's episodes). Nothing here prefetches - a show is only asked about
 * once its Detail screen or its order picker needs the answer.
 *
 * ## Auth
 *
 * `/login` takes `{"apikey": ...}` and returns a bearer token valid one month
 * (verified against the live Swagger on 2026-11-13). A user-supported key also
 * needs the subscriber PIN, and ONLY then: the docs are explicit that `pin` is
 * omitted entirely otherwise, so the body is built with the field absent rather
 * than blank. The PIN comes from the synced API-key slot, never from the APK
 * (see AppPreferences.getTvdbPin).
 *
 * A 401 re-logins once (single-flight, so ten parallel reads mint one token) and
 * retries that one call; a second 401 gives up and the caller answers F4's
 * "TMDB order, exactly as today".
 *
 * ## The credential pair (spec 2026-12-14, F1)
 *
 * A login carries one [TvdbCredentials] pair from [TvdbConfig.credentials]: the
 * viewer's own key (with their PIN), or the app's key (with a PIN only when one
 * is saved). If TVDB REFUSES a user pair (400/401/403), the refusal is remembered
 * by digest and the app's key with no PIN is used for that and later logins
 * until the pair changes - bad user credentials never take the feature down. A
 * 429 or a transport failure is not a refusal and triggers no fallback. Each
 * login attempt logs one line naming the leg, the fallback, the HTTP answer and
 * the failure class, never a value. A transport failure parks login briefly so
 * one screen's burst of reads makes one attempt, not one per read (2026-12-15).
 *
 * ## The empty-list trap
 *
 * An INVALID season type answers HTTP 200 with an EMPTY `episodes` array
 * (Jellyfin's tvdb plugin hit this; it is TVDB behaviour, not a bug in one
 * client). An empty answer is therefore never authoritative here: the caller
 * validates the type against the series' own `seasonTypes` first, and
 * [seriesEpisodes] reports [TvdbEpisodesRead.Empty] as its own fact rather than
 * an empty list, so nothing can renumber, hide or delete on it.
 *
 * ## Rate limits
 *
 * None is published - neither the Swagger, the repo README nor the
 * api-information page states one (checked 2026-11-13). That is not the same as
 * having none, so the client is conservative rather than clever: one in-flight
 * request at a time per call site, 500-episode pages (TVDB's own page size),
 * results cached for days (see TvdbOrderStore), and a 429 parks the leg for the
 * `Retry-After` it names instead of retrying inside the window.
 *
 * ## Pagination
 *
 * The `{seasonType}/{lang}` variant is NOT used: its `page` parameter is ignored
 * and it always answers the first 500 episodes (thetvdb/v4-api#74). The
 * untranslated `{seasonType}` endpoint paginates correctly and carries the same
 * numbers, which is all an order needs.
 */
internal object TvdbApiClient {

    private const val TAG = "Tvdb"

    private const val TIMEOUT_MS = 10_000L

    private val JSON = "application/json".toMediaType()

    /** Header-safe User-Agent: only printable ASCII ever reaches OkHttp. */
    private val userAgent = tvdbHeaderSafe(TvdbConfig.USER_AGENT, "KBStream")

    private val httpClient = BaseHttpClient.derived {
        callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    /** Raw-hit LRU for merged search (spec 2026-12-16, F1). */
    private val searchCache = TvdbSearchCache()

    /** TVDB's page size; a long-running show is a handful of pages. */
    private const val PAGE_SIZE_GUARD = 500

    /** A page loop can never run longer than this (a paging bug would). */
    private const val MAX_PAGES = 12

    /** The fallback park when a 429 names no usable `Retry-After`. */
    private const val DEFAULT_PARK_MS = 60_000L

    /**
     * Brief park after a transport login failure (spec 2026-12-15, F2).
     *
     * One Detail open fans out into several TVDB reads. Without this, each read
     * that finds no token posts `/login` again, so nine reads became nine login
     * attempts against the same dead path. Thirty seconds covers one screen's
     * burst without hiding a recovered connection for long.
     */
    private const val LOGIN_FAILURE_PARK_MS = 30_000L

    /** One login at a time: every concurrent read waits for the same token. */
    private val loginGate = Mutex()

    @Volatile
    private var memoryToken: String? = null

    @Volatile
    private var memoryTokenOwner: String? = null

    @Volatile
    private var parkedUntilMs = 0L

    private val parkedByOwner = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Until when a failed transport login suppresses another attempt. */
    @Volatile
    private var loginFailedUntilMs = 0L

    private val loginFailedByOwner = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun ownerKey(context: Context): String {
        val profile = runCatching {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(context) ?: "default"
        }.getOrDefault("default")
        val cred = runCatching { TvdbConfig.credentials(context).fingerprint }.getOrDefault("")
        return "$profile|$cred"
    }

    private fun parkFor(owner: String): Long =
        maxOf(parkedUntilMs, parkedByOwner[owner] ?: 0L)

    private fun loginFailureFor(owner: String): Long =
        maxOf(loginFailedUntilMs, loginFailedByOwner[owner] ?: 0L)

    /** Failure class of the last transport login failure, reported while parked. */
    @Volatile
    private var loginFailureClass: String = TVDB_ERR_NONE

    /**
     * The credential pair (by digest) whose user login TVDB refused (spec
     * 2026-12-14, F1). While this matches the pair in force, logins go straight
     * to the app's key with no PIN, so a bad user key costs one refusal and
     * never takes the feature down. Cleared when the pair changes, or by
     * [forgetSession].
     */
    @Volatile
    private var fallbackFingerprint: String? = null

    /** True while a 429's `Retry-After` window has not expired. */
    internal fun isParked(nowMs: Long = System.currentTimeMillis()): Boolean =
        parkedUntilMs > nowMs

    private fun isParked(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        parkFor(ownerKey(context)) > nowMs

    /** Test hook: forgets the in-memory token and the park windows. */
    internal fun resetForTest() {
        memoryToken = null
        memoryTokenOwner = null
        parkedUntilMs = 0L
        parkedByOwner.clear()
        loginFailedUntilMs = 0L
        loginFailedByOwner.clear()
        loginFailureClass = TVDB_ERR_NONE
        fallbackFingerprint = null
        searchCache.clear()
    }

    /**
     * Forgets the TVDB session, in memory and on disk, and the park window (spec
     * 2026-12-14, F1).
     *
     * Called when the key or the PIN changes: the token in hand was minted by a
     * login that carried the OLD credentials, and it keeps working until it
     * expires - so without this, a viewer who pastes a key or a PIN sees nothing
     * change for the rest of the token's life and concludes the field does
     * nothing. The park window goes too: a 429 earned by the old credentials
     * must not keep the new ones waiting. So does any remembered fallback: the
     * next read logs in again with whatever is now saved.
     */
    fun forgetSession(context: Context) {
        memoryToken = null
        memoryTokenOwner = null
        parkedUntilMs = 0L
        parkedByOwner.clear()
        loginFailedUntilMs = 0L
        loginFailedByOwner.clear()
        loginFailureClass = TVDB_ERR_NONE
        fallbackFingerprint = null
        searchCache.clear()
        runCatching { TvdbTokenStore(context.applicationContext).clear() }
        // And every show's failure park (spec 2026-12-14, F0): a park recorded
        // while the old credentials were in force must not hide the picker from
        // the new ones for the rest of its window.
        runCatching { TvdbOrderStore.clearAllFailures(context.applicationContext) }
    }

    // ── Reads ─────────────────────────────────────────────────────────────

    /**
     * One TVDB search for the merged Titles rail (spec 2026-12-16, F1).
     *
     * One untyped GET `/search?query=...&limit=20` through the existing
     * authorized read: lazy login, credential fallback, 401 retry, 429 park and
     * the foreground gate are all inherited. TVDB's own `type` filter would
     * need two calls; instead person/company/list rows are dropped here.
     *
     * Raw hits are cached per normalized query for six hours, including an
     * empty answer. Failures and parks are never cached. A cached hit returns
     * [TvdbSearchRead.Ok] with `cached = true` without a network call.
     */
    suspend fun searchTitles(
        context: Context,
        query: String,
        limit: Int = 20
    ): TvdbSearchRead {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return TvdbSearchRead.Failed
        if (!TvdbConfig.isConfigured(context)) return TvdbSearchRead.NotConfigured
        val profileScope = runCatching {
            com.kennyb1201.kbstream.data.sync.ProfileStorage.activeProfileId(context) ?: "default"
        }.getOrDefault("default")
        val cacheKey = "$profileScope|$trimmed"
        searchCache.get(cacheKey)?.let { hits ->
            return TvdbSearchRead.Ok(hits).also { it.cached = true }
        }
        if (isParked(context)) return TvdbSearchRead.Parked
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrNull()
            ?: return TvdbSearchRead.Failed
        val safeLimit = limit.coerceIn(1, 20)
        val url = if (safeLimit == 20) {
            "${TvdbConfig.API_BASE}/search?query=$encoded&limit=20"
        } else {
            "${TvdbConfig.API_BASE}/search?query=$encoded&limit=$safeLimit"
        }
        return when (val got = authorizedGet(context, url, allowPark = true)) {
            is Get.Ok -> {
                val data = got.body.optJSONArray("data") ?: return TvdbSearchRead.Failed
                val hits = ArrayList<TvdbSearchHit>(data.length())
                for (index in 0 until data.length()) {
                    parseSearchHit(data.optJSONObject(index))?.let { hits += it }
                }
                searchCache.put(cacheKey, hits)
                TvdbSearchRead.Ok(hits)
            }
            Get.Parked -> TvdbSearchRead.Parked
            Get.Unauthorized, is Get.LoginFailed -> TvdbSearchRead.Failed
            is Get.Http -> if (got.code == 429) TvdbSearchRead.Parked else TvdbSearchRead.Failed
            Get.Yielded -> TvdbSearchRead.Failed
        }
    }

    /**
     * The series' own `seasonTypes`, or null when TVDB has nothing to say.
     *
     * Null covers "not configured", "no tvdb id", a transport failure, a 404 and
     * an unreadable body alike - every one of those is F4's "this show has no
     * alternate orders" from the viewer's side.
     */
    suspend fun seriesSeasonTypes(context: Context, tvdbId: Int?): List<TvdbSeasonType>? =
        (seasonTypesRead(context, tvdbId) as? SeasonTypesRead.Ok)?.types

    /**
     * The same read as [seriesSeasonTypes], with the reason when it is not Ok
     * (spec 2026-12-14, F0).
     *
     * The picker's silent failure was that every leg answered `null`: no key, no
     * id, a refused login, a 429 park and an HTTP error were one indistinguishable
     * nothing. This carries the leg out so the Detail open can name it.
     */
    suspend fun seasonTypesRead(context: Context, tvdbId: Int?): SeasonTypesRead =
        seasonTypesRead(context, tvdbId, background = false)

    /** [seasonTypesRead] for background work (F6): yields to any foreground call. */
    internal suspend fun seasonTypesRead(
        context: Context,
        tvdbId: Int?,
        background: Boolean
    ): SeasonTypesRead {
        val id = tvdbId?.takeIf { it > 0 } ?: return SeasonTypesRead.Http(0)
        return when (
            val got = authorizedGet(
                context,
                "${TvdbConfig.API_BASE}/series/$id/extended",
                background = background
            )
        ) {
            is Get.Ok -> SeasonTypesRead.Ok(
                parseSeasonTypes(got.body.optJSONObject("data")).orEmpty()
            )
            Get.Parked -> SeasonTypesRead.Parked
            Get.Yielded -> SeasonTypesRead.Yielded
            is Get.LoginFailed -> SeasonTypesRead.LoginFailed(got.code)
            Get.Unauthorized -> SeasonTypesRead.LoginFailed(401)
            is Get.Http -> SeasonTypesRead.Http(got.code)
        }
    }

    /**
     * One order's episode list for a series, every page.
     *
     * [TvdbEpisodesRead.Empty] is a distinct answer on purpose: it is what an
     * unknown season type returns, and the one thing the caller must never
     * mistake for "this order has no episodes".
     */
    suspend fun seriesEpisodes(
        context: Context,
        tvdbId: Int?,
        seasonType: String
    ): TvdbEpisodesRead = seriesEpisodes(context, tvdbId, seasonType, background = false)

    /** [seriesEpisodes] for background work (F6): yields to any foreground call. */
    internal suspend fun seriesEpisodes(
        context: Context,
        tvdbId: Int?,
        seasonType: String,
        background: Boolean
    ): TvdbEpisodesRead {
        val id = tvdbId?.takeIf { it > 0 } ?: return TvdbEpisodesRead.Failed("no tvdb id")
        val type = seasonType.trim()
        if (type.isEmpty()) return TvdbEpisodesRead.Failed("no season type")
        if (!TvdbConfig.isConfigured(context)) return TvdbEpisodesRead.NotConfigured

        val out = ArrayList<TvdbEpisodeRecord>()
        var page = 0

        while (page < MAX_PAGES) {
            if (isParked()) return TvdbEpisodesRead.Parked

            val url =
                "${TvdbConfig.API_BASE}/series/$id/episodes/$type?page=$page"
            val got = authorizedGet(context, url, allowPark = true, background = background)
            if (got is Get.Yielded) return TvdbEpisodesRead.Yielded
            val body = (got as? Get.Ok)?.body
                ?: return if (out.isEmpty()) {
                    TvdbEpisodesRead.Failed("read failed")
                } else {
                    TvdbEpisodesRead.Ok(out)
                }

            val data = body.optJSONObject("data")
            val rows = data?.optJSONArray("episodes") ?: return TvdbEpisodesRead.Failed("no episodes array")
            for (index in 0 until rows.length()) {
                parseEpisode(rows.optJSONObject(index))?.let { out += it }
            }

            // The paging contract: `links.next` is null on the last page. A bare
            // short page is NOT trusted as the end (the documented page size is
            // 500, but a filtered response can be shorter and still have more),
            // so only an explicit next ends the loop otherwise.
            val next = body.optJSONObject("links")?.optString("next")?.trim().orEmpty()
            if (next.isEmpty() || next == "null") break
            if (rows.length() < PAGE_SIZE_GUARD / 4) break
            page++
        }

        // Nothing parsed on page 0 is the invalid-type answer, not an order with
        // no episodes: kept as its own signal so the caller can refuse to
        // renumber (see the class docs).
        if (out.isEmpty()) return TvdbEpisodesRead.Empty
        return TvdbEpisodesRead.Ok(out)
    }

    /**
     * The full series extended record (spec 2026-12-14, F7-F16):
     * `GET /series/{id}/extended?meta=translations`.
     *
     * Returned raw so [TvdbExtrasRepository] caches the same JSON the parser
     * reads; every blank field is "TVDB did not say", never an error.
     */
    suspend fun seriesExtrasRaw(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): JSONObject? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        return authorizedJson(
            context,
            "${TvdbConfig.API_BASE}/series/$id/extended?meta=translations",
            background = background
        )?.optJSONObject("data")
    }

    /** The movie extended record (spec 2026-12-14, F17). */
    suspend fun movieExtrasRaw(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): JSONObject? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        return authorizedJson(
            context,
            "${TvdbConfig.API_BASE}/movies/$id/extended?meta=translations",
            background = background
        )?.optJSONObject("data")
    }

    /** One episode's extended record (spec 2026-12-14, F9/F11/F19). */
    suspend fun episodeExtrasRaw(
        context: Context,
        episodeId: Int?,
        background: Boolean = false
    ): JSONObject? {
        val id = episodeId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        return authorizedJson(
            context,
            "${TvdbConfig.API_BASE}/episodes/$id/extended?meta=translations",
            background = background
        )?.optJSONObject("data")
    }

    /** One curated TVDB list (spec 2026-12-14, F18): `GET /lists/{id}/extended`. */
    suspend fun listRaw(
        context: Context,
        listId: Int?,
        background: Boolean = false
    ): JSONObject? {
        val id = listId?.takeIf { it > 0 } ?: return null
        if (!TvdbConfig.isConfigured(context)) return null
        return authorizedJson(
            context,
            "${TvdbConfig.API_BASE}/lists/$id/extended",
            background = background
        )?.optJSONObject("data")
    }

    /**
     * The series' artwork rows (spec 2026-12-14, F4): `GET /series/{id}/artworks`.
     *
     * Returns null on any failure; an empty list is a real answer (no art).
     */
    suspend fun seriesArtworks(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): List<TvdbArtwork>? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        return when (
            val got = authorizedGet(
                context,
                "${TvdbConfig.API_BASE}/series/$id/artworks",
                background = background
            )
        ) {
            is Get.Ok -> parseTvdbArtworks(got.body.optJSONObject("data"))
            else -> null
        }
    }

    /**
     * The IMDb/TMDB ids a TVDB series record carries (spec 2026-12-14, F3):
     * `GET /series/{id}/extended`'s `remoteIds` array.
     */
    suspend fun seriesRemoteIds(
        context: Context,
        tvdbId: Int?,
        background: Boolean = false
    ): TvdbRemoteIds? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        return when (
            val got = authorizedGet(
                context,
                "${TvdbConfig.API_BASE}/series/$id/extended",
                background = background
            )
        ) {
            is Get.Ok -> parseRemoteIds(got.body.optJSONObject("data"))
            else -> null
        }
    }

    /**
     * One page of TVDB's updates feed (spec 2026-12-14, F5):
     * `GET /updates?since=<unix seconds>&type=series&page=N`.
     *
     * [sinceSeconds] must be less than 90 days old or TVDB answers 400; the
     * caller clamps it. Null on failure, so a failed round records no timestamp.
     */
    suspend fun updates(
        context: Context,
        sinceSeconds: Long,
        page: Int = 0,
        background: Boolean = false
    ): TvdbUpdatesPage? {
        if (!TvdbConfig.isConfigured(context) || sinceSeconds <= 0L) return null
        val url = "${TvdbConfig.API_BASE}/updates?since=$sinceSeconds&type=series&page=$page"
        return when (
            val got = authorizedGet(context, url, background = background)
        ) {
            is Get.Ok -> {
                val body = got.body
                val rows = body.optJSONObject("data")?.optJSONArray("data")
                    ?: body.optJSONArray("data")
                    ?: return TvdbUpdatesPage(emptyList(), hasNext = false)
                val seriesIds = ArrayList<Int>(rows.length())
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val type = row.optString("recordType").ifBlank { row.optString("entityType") }
                    if (!type.equals("series", ignoreCase = true)) continue
                    val id = row.optInt("recordId", 0).takeIf { it > 0 } ?: continue
                    seriesIds += id
                }
                val next = body.optJSONObject("links")?.optString("next").orEmpty()
                TvdbUpdatesPage(
                    seriesIds = seriesIds.distinct(),
                    hasNext = next.isNotBlank() && next != "null"
                )
            }
            else -> null
        }
    }

    // ── HTTP ──────────────────────────────────────────────────────────────

    private suspend fun authorizedJson(
        context: Context,
        url: String,
        allowPark: Boolean = false,
        background: Boolean = false
    ): JSONObject? = (authorizedGet(context, url, allowPark, background) as? Get.Ok)?.body

    /** True when this call runs inside a background (prefetch/updates) call (F6). */
    private suspend fun inBackgroundCall(): Boolean =
        kotlin.coroutines.coroutineContext[TvdbBackgroundCall] != null

    /**
     * One authorized read, with the 401 retry, keeping the outcome (F0).
     *
     * [authorizedJson] answers only the body, which is what every caller wanted
     * until the picker had to say WHY it had nothing.
     */
    private suspend fun authorizedGet(
        context: Context,
        url: String,
        allowPark: Boolean = false,
        background: Boolean = false
    ): Get = withContext(
        if (background) Dispatchers.IO + TvdbBackgroundCall() else Dispatchers.IO
    ) {
        // Background work yields to any foreground call (spec 2026-12-14, F6).
        if (background && TvdbForegroundGate.busy()) return@withContext Get.Yielded
        val foreground = !background
        if (foreground) TvdbForegroundGate.enter()
        try {
            val first = execute(context, url, forceLogin = false, allowPark = allowPark)
            if (first is Get.Unauthorized) {
                if (background && TvdbForegroundGate.busy()) return@withContext Get.Yielded
                // Single-flight re-login, then ONE retry of this call. Anything
                // that fails again is final - a loop here would hammer a key that
                // is genuinely refused.
                execute(context, url, forceLogin = true, allowPark = allowPark)
            } else {
                first
            }
        } finally {
            if (foreground) TvdbForegroundGate.exit()
        }
    }

    private sealed interface Get {
        data class Ok(val body: JSONObject) : Get
        data object Unauthorized : Get

        /**
         * No token could be minted: the login was refused or could not finish.
         * [code] is the HTTP answer of the attempt; 0 means none came back.
         */
        data class LoginFailed(val code: Int) : Get

        data object Parked : Get

        /** Background work stopped because a foreground call is active (F6). */
        data object Yielded : Get

        /** An HTTP answer that is not a success; 0 means no answer at all. */
        data class Http(val code: Int) : Get
    }

    /** The outcome of one `seasonTypes` read, with the reason when it is not Ok (F0). */
    internal sealed interface SeasonTypesRead {
        data class Ok(val types: List<TvdbSeasonType>) : SeasonTypesRead

        /**
         * No token could be minted: the login was refused or could not finish.
         * [code] rides into the `tvdb.orders` reason (`login-failed-http-<code>`).
         */
        data class LoginFailed(val code: Int) : SeasonTypesRead

        /** A 429 park window is open. */
        data object Parked : SeasonTypesRead

        /** Background work yielded to a foreground call (F6). */
        data object Yielded : SeasonTypesRead

        /** TVDB answered an HTTP error; 0 means no answer at all. */
        data class Http(val code: Int) : SeasonTypesRead
    }

    private suspend fun execute(
        context: Context,
        url: String,
        forceLogin: Boolean,
        allowPark: Boolean
    ): Get {
        if (inBackgroundCall() && TvdbForegroundGate.busy()) return Get.Yielded
        val loginOutcome = login(context, forceLogin)
        val token = (loginOutcome as? LoginOutcome.Token)?.value
            ?.takeIf { tvdbTokenShapeOk(it) }
            ?: return Get.LoginFailed(loginOutcome.code)

        return runCatching {
            // The request is BUILT inside the guard, not before it. OkHttp throws
            // from `url(...)` on a string without a scheme, and that call used to
            // sit outside this runCatching - so a malformed URL became an
            // uncaught fatal in a coroutine instead of "TVDB has nothing to say"
            // (Sentry ANDROID-1E). Whatever produces the bad string, the leg now
            // degrades the way every other TVDB failure does.
            val request =
                Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()

            httpClient.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        val text = response.body?.string().orEmpty()
                        Get.Ok(JSONObject(text))
                    }
                    response.code == 401 -> Get.Unauthorized
                    response.code == 429 -> {
                        val parkMs = retryAfterMs(response.header("Retry-After"))
                        parkedByOwner[ownerKey(context)] =
                            System.currentTimeMillis() + parkMs
                        Log.w(TAG, "TVDB parked for ${parkMs}ms (429)")
                        if (allowPark) Get.Parked else Get.Http(429)
                    }
                    else -> {
                        Log.w(TAG, "TVDB read ${response.code} for ${url.substringBefore('?')}")
                        Get.Http(response.code)
                    }
                }
            }
        }.getOrElse { error ->
            Log.w(TAG, "TVDB read failed: ${error.javaClass.simpleName}")
            // 0 is "no HTTP answer": a transport failure, which the picker's
            // diagnostics line reports as http-0 rather than as a refusal.
            Get.Http(0)
        }
    }

    /**
     * One login attempt's outcome (spec 2026-12-14, F1; HTTP code 2026-12-15;
     * failure class 2026-12-15 F1).
     *
     * [code] is the HTTP answer of the attempt, carried into the diagnostics
     * line and the `tvdb.orders` reason so a failure names why it failed - a
     * field paste could only say "login-failed". 0 means no HTTP answer
     * (transport failure). [errorClass] is the transport class from the actual
     * exception, or `no-token` for a 2xx without a token; `none` when a real
     * HTTP answer arrived (including a refusal).
     */
    private sealed interface LoginOutcome {
        val code: Int
        val errorClass: String

        data class Token(val value: String, override val code: Int) : LoginOutcome {
            override val errorClass: String get() = TVDB_ERR_NONE
        }

        /** TVDB refused the credentials (400/401/403). */
        data class Rejected(override val code: Int) : LoginOutcome {
            override val errorClass: String get() = TVDB_ERR_NONE
        }

        /** Anything else: transport (0), 5xx, 429, or a 2xx with no token. */
        data class Failed(
            override val code: Int,
            override val errorClass: String = TVDB_ERR_NONE,
            /** Top app frame, class + method only, for diagnostics (fix round 2). */
            val failureAt: String = "",
            /** Sanitized exception message, credential values reduced to shape. */
            val failureMessage: String = ""
        ) : LoginOutcome
    }

    /**
     * `POST /login` for one explicit credential pair, touching no state.
     *
     * The token is not cached and the park window is not moved: [login] keeps
     * what it gets, and [probe] must be able to ask without disturbing a
     * working session. Both go through here, so the Settings probe tests the
     * very request the next read would make - not a copy of it.
     *
     * The PIN field is added only when one is present: the docs instruct
     * clients without a user-supported key to remove `pin` from the call
     * entirely, and a blank string is not the same request.
     */
    private suspend fun requestLogin(rawApiKey: String, rawPin: String): LoginOutcome {
        if (rawApiKey.isBlank()) return LoginOutcome.Failed(0)
        // Normalize once, here, so no whitespace, line break or control char
        // ever reaches request construction raw (fix round 2).
        val apiKey = tvdbRequestCredential(rawApiKey) ?: return LoginOutcome.Failed(
            0,
            TVDB_ERR_INVALID_CREDENTIAL,
            failureAt = "TvdbApiClient.requestLogin",
            failureMessage = "credential contains whitespace or control characters"
        )
        if (apiKey.isEmpty()) return LoginOutcome.Failed(0)
        val pin = if (rawPin.isBlank()) "" else {
            tvdbRequestCredential(rawPin) ?: return LoginOutcome.Failed(
                0,
                TVDB_ERR_INVALID_CREDENTIAL,
                failureAt = "TvdbApiClient.requestLogin",
                failureMessage = "credential contains whitespace or control characters"
            )
        }
        val payload = JSONObject().put("apikey", apiKey)
        if (pin.isNotBlank()) payload.put("pin", pin)
        return withContext(Dispatchers.IO) {
            runCatching {
                // Built inside the guard for the same reason as [execute]: a URL
                // OkHttp refuses is a failed login, never a process death
                // (Sentry ANDROID-1E - this is the exact frame that crashed).
                val request =
                    Request.Builder()
                        .url("${TvdbConfig.API_BASE}/login")
                        .header("User-Agent", userAgent)
                        .header("Accept", "application/json")
                        .post(payload.toString().toRequestBody(JSON))
                        .build()

                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val parsed = runCatching {
                                JSONObject(response.body?.string().orEmpty())
                            }.getOrNull()
                            val token = tvdbSafeToken(
                                parsed?.optJSONObject("data")?.optString("token")
                            )
                            if (token == null) {
                                LoginOutcome.Failed(response.code, TVDB_ERR_NO_TOKEN)
                            } else {
                                LoginOutcome.Token(token, response.code)
                            }
                        }
                        // 400, 401 and 403 are how TVDB says the key (or the
                        // PIN the key type needs) is not accepted. Anything
                        // else is the service talking, not the credentials: it
                        // must neither be remembered as a refusal nor trigger
                        // the fallback.
                        tvdbLoginRejectedCode(response.code) -> {
                            Log.w(TAG, "TVDB login refused (${response.code})")
                            LoginOutcome.Rejected(response.code)
                        }
                        else -> {
                            Log.w(TAG, "TVDB login ${response.code}")
                            LoginOutcome.Failed(response.code)
                        }
                    }
                }
            }.getOrElse { error ->
                Log.w(TAG, "TVDB login failed: ${error.javaClass.simpleName}")
                LoginOutcome.Failed(0, tvdbFailureClass(error)).copy(
                    failureAt = tvdbThrowingFrame(error),
                    failureMessage = tvdbSanitizedFailureMessage(
                        error,
                        listOf(rawApiKey, rawPin, apiKey, pin)
                    )
                )
            }
        }
    }

    /**
     * Tests the credential pair a Settings row just saved (spec 2026-12-14, F1;
     * failure class 2026-12-15 F3).
     *
     * Never throws and never logs a value: the caller stores the verdict under
     * the pair's digest and shows Working / Rejected / Unreachable from it. The
     * failure class rides only when no HTTP answer arrived or the 2xx carried no
     * token; `http-<code>` names any other HTTP failure for the status line.
     */
    suspend fun probe(apiKey: String, pin: String): TvdbProbeOutcome {
        TvdbForegroundGate.enter()
        try {
            return when (val outcome = requestLogin(apiKey, pin)) {
                is LoginOutcome.Token -> TvdbProbeOutcome(TvdbProbeResult.WORKING)
                is LoginOutcome.Rejected -> TvdbProbeOutcome(TvdbProbeResult.REJECTED)
                is LoginOutcome.Failed -> TvdbProbeOutcome(
                    TvdbProbeResult.UNREACHABLE,
                    outcome.errorClass.takeIf { it != TVDB_ERR_NONE } ?: "http-${outcome.code}"
                )
            }
        } finally {
            TvdbForegroundGate.exit()
        }
    }

    /**
     * `POST /login`, single-flight.
     *
     * A refused USER credential pair (own key, or a PIN on the app's key) never
     * takes the feature down (spec 2026-12-14, F1): the refusal (400/401/403)
     * is remembered for that pair by digest, and the app's key - with no PIN -
     * is used for this and every later call until the pair changes. A refusal of
     * the app's own key has nothing to fall back to, and is simply a failed login.
     *
     * [forceLogin] is the 401 retry and the credential change: it bypasses the
     * in-memory and stored tokens, drops the stored copy, and mints fresh. It
     * used to be ignored here, which meant the retry sent the token TVDB had
     * just refused and every read stayed dead until the token expired (F0).
     *
     * One diagnostics line per login attempt, naming only the leg, the fallback,
     * the HTTP answer and the failure class: `tvdb key=user fallback=0 http=0
     * err=timeout`, `tvdb key=builtin fallback=1 http=200 err=none`,
     * `tvdb key=builtin fallback=0 http=200 err=none`. `http=0` is a transport
     * failure and `err` names it. A brief transport park suppresses the other
     * reads in the same burst; those return the remembered failure without a
     * new line. No key, PIN or digest is ever printed.
     */
    private suspend fun login(
        context: Context,
        forceLogin: Boolean = false
    ): LoginOutcome = loginGate.withLock {
        val background = inBackgroundCall()
        if (background && TvdbForegroundGate.busy()) return@withLock LoginOutcome.Failed(0)
        val store = TvdbTokenStore(context)
        val owner = ownerKey(context)
        // A forced login is the 401 retry or a credential change: the token in
        // hand is the one TVDB just refused, so neither cache may answer. The
        // stored copy is cleared as well, or the next process start would read
        // the refused token back and the feature would be dead again (F0).
        val stored = if (forceLogin) null else store.token()
        val memoryUsable = memoryToken?.takeIf { memoryTokenOwner == owner }
        when (val step = tvdbTokenStep(forceLogin, memoryUsable, stored)) {
            is TvdbTokenStep.Use -> {
                memoryToken = step.token
                memoryTokenOwner = owner
                // A cached token answers without an HTTP call; no login line.
                return@withLock LoginOutcome.Token(step.token, 200)
            }
            TvdbTokenStep.Mint -> Unit
        }
        if (forceLogin) {
            memoryToken = null
            memoryTokenOwner = null
            runCatching { store.clear() }
        }
        // A transport failure parks the login briefly (spec 2026-12-15, F2):
        // the other reads in the same Detail open reuse the failure instead of
        // each posting `/login` again. A forced login (401 retry or credential
        // change) bypasses the park.
        val nowMs = System.currentTimeMillis()
        val ownLoginFailure = loginFailureFor(owner)
        if (!forceLogin && ownLoginFailure > nowMs) {
            return@withLock LoginOutcome.Failed(0, loginFailureClass)
        }
        if (ownLoginFailure != 0L && ownLoginFailure <= nowMs) {
            loginFailedByOwner.remove(owner)
            if (loginFailedUntilMs <= nowMs) loginFailedUntilMs = 0L
            loginFailureClass = TVDB_ERR_NONE
        }

        val creds = TvdbConfig.credentials(context)
        if (creds.apiKey.isBlank()) return@withLock LoginOutcome.Failed(0)

        // The fallback marker is about ONE credential pair: as soon as the pair
        // in force differs, the old refusal no longer applies.
        if (fallbackFingerprint != null && fallbackFingerprint != creds.fingerprint) {
            fallbackFingerprint = null
        }

        // The built-in leg is: the app's key with NO PIN - the thing a refused
        // user pair falls back to, and what a build with nothing saved uses.
        val builtIn = TvdbCredentials(TvdbConfig.apiKey, "", TvdbKeyLeg.BUILTIN)
        var usedLeg = creds.leg
        var usedFallback = false

        var outcome: LoginOutcome = when {
            creds.isUser && fallbackFingerprint == creds.fingerprint -> {
                usedLeg = TvdbKeyLeg.BUILTIN
                usedFallback = true
                requestLogin(builtIn.apiKey, builtIn.pin)
            }
            creds.isUser -> requestLogin(creds.apiKey, creds.pin)
            else -> requestLogin(builtIn.apiKey, builtIn.pin)
        }

        if (outcome is LoginOutcome.Rejected && creds.isUser && !usedFallback) {
            // Bad user credentials never take the feature down: remember the
            // refusal (and the Rejected verdict the Settings row reads) for this
            // pair and use the app's key, with no PIN, for this and every later
            // call until the pair changes.
            AppPreferences.markTvdbRejected(context, creds.fingerprint)
            fallbackFingerprint = creds.fingerprint
            if (builtIn.apiKey.isNotBlank()) {
                usedLeg = TvdbKeyLeg.BUILTIN
                usedFallback = true
                outcome = requestLogin(builtIn.apiKey, builtIn.pin)
            }
        }

        // The app key's verdict follows from any real login with the built-in
        // leg (F0/F1 follow-up 2), so a Detail open is a probe that costs no
        // extra call. A transport failure proves nothing and records nothing.
        if (builtIn.apiKey.isNotBlank() && usedLeg == TvdbKeyLeg.BUILTIN) {
            when (outcome) {
                is LoginOutcome.Token ->
                    AppPreferences.markTvdbVerified(context, builtIn.fingerprint)
                is LoginOutcome.Rejected ->
                    AppPreferences.markTvdbRejected(context, builtIn.fingerprint)
                is LoginOutcome.Failed -> Unit
            }
        }

        // A transport failure records no Working/Rejected verdict and triggers
        // no fallback. It records the reachability status (F3) and parks briefly
        // so the burst of reads in one Detail open cannot hammer `/login` (F2).
        val transportFailure = outcome is LoginOutcome.Failed &&
            outcome.code == 0 &&
            outcome.errorClass != TVDB_ERR_NONE
        if (transportFailure) {
            val failed = outcome as LoginOutcome.Failed
            val failedFingerprint =
                if (usedLeg == TvdbKeyLeg.BUILTIN) builtIn.fingerprint else creds.fingerprint
            AppPreferences.markTvdbUnreachable(context, failedFingerprint, failed.errorClass)
            loginFailureClass = failed.errorClass
            loginFailedByOwner[owner] = System.currentTimeMillis() + LOGIN_FAILURE_PARK_MS
        } else if (outcome !is LoginOutcome.Failed || outcome.code != 0) {
            loginFailedByOwner.remove(owner)
            loginFailureClass = TVDB_ERR_NONE
        }

        val token = (outcome as? LoginOutcome.Token)?.value
        val failureDetail = (outcome as? LoginOutcome.Failed)?.let { failed ->
            buildString {
                if (failed.failureAt.isNotBlank()) append(" at=${failed.failureAt}")
                if (failed.failureMessage.isNotBlank()) append(" msg=${failed.failureMessage}")
            }
        }.orEmpty()
        val loginLine = "tvdb key=${if (usedLeg == TvdbKeyLeg.USER) "user" else "builtin"} " +
            "fallback=${if (usedFallback) 1 else 0} http=${outcome.code} " +
            "err=${outcome.errorClass}$failureDetail host=${TvdbConfig.API_HOST}"
        Log.i(TAG, loginLine)
        // The login's leg, fallback and HTTP answer travel in the paste beside
        // tvdb.orders (F0, follow-up 3): logcat alone left a failed login
        // unexplained, and without the code "login-failed" hid the reason.
        TvdbTrace.note(loginLine)
        if (token.isNullOrEmpty()) return@withLock outcome

        memoryToken = token
        memoryTokenOwner = owner
        store.save(
            token = token,
            expiresAtMs = System.currentTimeMillis() + TvdbTokenStore.TOKEN_LIFETIME_MS
        )
        outcome
    }

    // ── Parsing ───────────────────────────────────────────────────────────

    private fun parseSeasonTypes(data: JSONObject?): List<TvdbSeasonType>? {
        val rows = data?.optJSONArray("seasonTypes") ?: return null
        val out = ArrayList<TvdbSeasonType>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val type = row.optString("type").trim()
            val name = row.optString("name").trim()
            if (type.isEmpty()) continue
            out += TvdbSeasonType(
                name = name.ifEmpty { type },
                type = type,
                alternateName = row.optString("alternateName").trim().takeIf { it.isNotEmpty() }
            )
        }
        return out
    }

    /**
     * One episode record. `number` is the order's own number; a record with no
     * usable number is not an episode this app can show, so it is dropped rather
     * than numbered 0 (the same rule
     * [com.kennyb1201.kbstream.data.namedEpisodeNumber] applies everywhere else).
     */
    private fun parseEpisode(row: JSONObject?): TvdbEpisodeRecord? {
        val node = row ?: return null
        val number = node.optInt("number", 0).takeIf { it > 0 } ?: return null
        val season = node.optInt("seasonNumber", 0).takeIf { it >= 0 } ?: 0
        return TvdbEpisodeRecord(
            season = season,
            number = number,
            name = node.optString("name").trim().takeIf { it.isNotEmpty() },
            airDate = node.optString("aired").trim().takeIf { it.isNotEmpty() },
            runtimeMinutes = node.optInt("runtime", 0).takeIf { it > 0 },
            overview = node.optString("overview").trim().takeIf { it.isNotEmpty() },
            image = node.optString("image").trim().takeIf { it.isNotEmpty() },
            id = node.optInt("id", 0).takeIf { it > 0 },
            finaleType = node.optString("finaleType").trim().takeIf { it.isNotEmpty() }
        )
    }

    /** Parses `data.remoteIds` from /series/{id}/extended (F3). */
    private fun parseRemoteIds(data: JSONObject?): TvdbRemoteIds? =
        collectRemoteIds(data?.optJSONArray("remoteIds"))

    /**
     * One `/search` row (spec 2026-12-16, F1). Non-title rows and malformed
     * rows answer null so the leg skips them without throwing.
     */
    internal fun parseSearchHit(row: JSONObject?): TvdbSearchHit? {
        val node = row ?: return null
        val idRaw = node.opt("tvdb_id")
        val tvdbId = when (idRaw) {
            is Number -> idRaw.toInt()
            is String -> idRaw.trim().toIntOrNull()
            else -> null
        }?.takeIf { it > 0 } ?: return null
        val type = when (node.optString("type").trim().lowercase(Locale.ROOT)) {
            "series", "tv" -> "series"
            "movie" -> "movie"
            else -> return null
        }
        val name = node.optString("name").trim().takeIf { it.isNotEmpty() } ?: return null
        val aliases = buildList {
            val rows = node.optJSONArray("aliases")
            if (rows != null) {
                for (index in 0 until rows.length()) {
                    val alias = rows.opt(index) as? String ?: continue
                    val cleaned = alias.trim()
                    if (cleaned.isNotEmpty() && cleaned != name && cleaned !in this) {
                        add(cleaned)
                    }
                }
            }
        }
        val year = parseSearchYear(node.opt("year"))
            ?: parseSearchYear(node.opt("first_air_time"))
        val poster = node.optString("image_url").trim().takeIf { it.isNotEmpty() }
            ?: node.optString("poster").trim().takeIf { it.isNotEmpty() }
        val remote = collectRemoteIds(
            node.optJSONArray("remote_ids") ?: node.optJSONArray("remoteIds")
        )
        return TvdbSearchHit(
            tvdbId = tvdbId,
            type = type,
            name = name,
            aliases = aliases,
            year = year,
            posterUrl = poster,
            imdbId = remote.imdbId,
            tmdbId = remote.tmdbId
        )
    }

    private fun parseSearchYear(raw: Any?): Int? {
        val year = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().take(4).toIntOrNull()
            else -> null
        }
        return year?.takeIf { it in 1800..2200 }
    }

    /**
     * The shared remote-id rules (F3 and the merged search, 2026-12-16):
     * IMDB is a `tt...` under sourceName "IMDB"; TMDB is a positive numeric id
     * under any sourceName containing "moviedb" (TheMovieDB.com) or "tmdb".
     */
    private fun collectRemoteIds(rows: org.json.JSONArray?): TvdbRemoteIds {
        if (rows == null) return TvdbRemoteIds()
        var imdb: String? = null
        var tmdb: Int? = null
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val source = row.optString("sourceName").trim()
            val type = row.optInt("type", 0)
            val idRaw = row.opt("id")
            val id = when (idRaw) {
                is Number -> idRaw.toString()
                is String -> idRaw.trim()
                else -> ""
            }
            if (id.isEmpty()) continue
            val isImdb = source.equals("imdb", ignoreCase = true) ||
                (source.isEmpty() && type == 2)
            val isTmdb = "moviedb" in source.lowercase(Locale.ROOT) ||
                source.equals("tmdb", ignoreCase = true) ||
                (source.isEmpty() && type == 12)
            when {
                isImdb && id.startsWith("tt") ->
                    if (imdb == null) imdb = id
                isTmdb ->
                    if (tmdb == null) tmdb = id.toIntOrNull()?.takeIf { it > 0 }
            }
        }
        return TvdbRemoteIds(imdbId = imdb, tmdbId = tmdb)
    }

    /**
     * `Retry-After` as milliseconds. The header is seconds in TVDB's responses
     * (the HTTP-date form is legal but never observed); anything unparseable or
     * non-positive falls back to a minute rather than retrying immediately.
     */
    internal fun retryAfterMs(header: String?): Long {
        val seconds = header?.trim()?.toLongOrNull() ?: return DEFAULT_PARK_MS
        if (seconds <= 0L) return DEFAULT_PARK_MS
        return (seconds * 1000L).coerceAtMost(15L * 60L * 1000L)
    }
}

/** What one order's episode read produced. */
internal sealed interface TvdbEpisodesRead {
    data class Ok(val episodes: List<TvdbEpisodeRecord>) : TvdbEpisodesRead

    /**
     * HTTP 200 with an empty `episodes` array - what an unknown season type
     * answers. Never authoritative: the caller refuses to renumber on it.
     */
    data object Empty : TvdbEpisodesRead

    /** No project key in this build. */
    data object NotConfigured : TvdbEpisodesRead

    /** A 429's window is still open. */
    data object Parked : TvdbEpisodesRead

    /** Background work yielded to a foreground call (F6). */
    data object Yielded : TvdbEpisodesRead

    data class Failed(val reason: String) : TvdbEpisodesRead
}

/** The remote ids a TVDB series record carries (F3). */
internal data class TvdbRemoteIds(
    val imdbId: String? = null,
    val tmdbId: Int? = null
)

/** One page of the TVDB series updates feed (F5). */
internal data class TvdbUpdatesPage(
    val seriesIds: List<Int>,
    val hasNext: Boolean
)
