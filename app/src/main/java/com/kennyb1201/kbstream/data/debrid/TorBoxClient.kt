package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.network.awaitResponse
import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import com.kennyb1201.kbstream.data.reporting.TorBoxFunnel
import com.kennyb1201.kbstream.data.reporting.TorBoxTrace
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Asks TorBox which torrent hashes it already holds, so a source the viewer's
 * own debrid account can serve straight off its CDN can be marked in the
 * picker.
 *
 * This is the other half of the buffering problem the ranker attacks. The
 * ranker can only read what an add-on *claims* about a source; a cached hash
 * is a fact about the viewer's own account — the file is already on TorBox's
 * servers, so it starts at once with no peers to find and no torrent-side
 * stall. Stremio's own debrid add-ons work this way; this brings the same
 * signal to sources from any add-on.
 *
 * One batched request per fetch (the API takes comma-separated hashes, ~100 at
 * a time), and every answer is memoized for [CACHE_TTL_MS] — the endpoint
 * itself caches for an hour, so asking more often than that only burns rate
 * limit. Inert without an API key (see AppPreferences.getTorboxApiKey), the same
 * way the OpenSubtitles search is.
 *
 * Lives outside the ranker: it needs the network and a key, and the ranker is a
 * pure object. The badge it produces is attached after ranking (see
 * [TorBoxCachedBadges]).
 */
/** E2: result of checking a painted row identity against the LIVE account item. */
internal enum class CloudVerifyResult { LIVE, STALE, UNAVAILABLE }

internal object TorBoxClient {

    private const val TAG = "TORBOX"
    private const val BASE = "https://api.torbox.app/v1/api/torrents/checkcached"

    /** The account's own TorBox library: everything in its cloud. */
    private const val MYLIST_URL = "https://api.torbox.app/v1/api/torrents/mylist"

    /** Account plan, expiry and cooldown; no `settings` query is sent. */
    private const val ACCOUNT_URL = "https://api.torbox.app/v1/api/user/me"
    private const val WEBLIST_URL = "https://api.torbox.app/v1/api/webdl/mylist"
    private const val WEB_HOSTERS_URL = "https://api.torbox.app/v1/api/webdl/hosters"
    private const val CONTROL_TORRENT_URL = "https://api.torbox.app/v1/api/torrents/controltorrent"
    private const val CONTROL_WEB_URL = "https://api.torbox.app/v1/api/webdl/controlwebdownload"
    private const val CREATE_WEB_URL = "https://api.torbox.app/v1/api/webdl/createwebdownload"
    private const val CREATE_TORRENT_URL = "https://api.torbox.app/v1/api/torrents/createtorrent"
    private const val PAGE_LIMIT = 1000

    /** Failure routes for the two cloud list legs, safe for diagnostics. */
    private const val ROUTE_TORRENTS = "mylist"
    private const val ROUTE_WEB = "webdl-mylist"

    /** Last classified failure per cloud list route (no token material). */
    private val lastFailures = ConcurrentHashMap<String, CloudReadFailure>()

    /** Batch H4: a failed checkcached batch is not re-asked inside this TTL. */
    private const val CHECK_FAILED_TTL_MS = 60_000L

    /** The API caps a query at ~100 hashes; larger lists are split into chunks. */
    internal const val BATCH_SIZE = 100

    /**
     * How many of those chunks may be in flight at once (spec F3).
     *
     * Two or three keeps a big season to a couple of round trips instead of a
     * queue of them without turning a picker open into a burst of requests at
     * the account's rate limit - the same limit the resolver's own failures
     * come from.
     */
    internal const val BATCH_CONCURRENCY = 3

    /**
     * How long an answer is trusted. Matches TorBox's own one-hour cache, so the
     * second request would be answered from their side anyway.
     */
    internal const val CACHE_TTL_MS = 60 * 60_000L

    // Lazy so the pure parts of this object (notably [parseCached], which the
    // unit tests exercise) can be reached without building an HTTP client.
    private val client by lazy {
        BaseHttpClient.derived {
            connectTimeout(10, TimeUnit.SECONDS)
            readTimeout(20, TimeUnit.SECONDS)
            // A wall-clock ceiling on the whole call (audit P2/P8 class): the
            // cached-hash answer is a cosmetic chip, and a hung connection used
            // to sit on the picker's path with no overall bound at all.
            callTimeout(15, TimeUnit.SECONDS)
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private class Entry(
        val cached: Boolean,
        val atMs: Long,
        val files: List<TorBoxCachedFile> = emptyList()
    )

    /** Process-wide memo: fingerprint|hash -> (cached, when learned). */
    private val cache = ConcurrentHashMap<String, Entry>()

    /** Batch H4: fingerprint|hash -> time until which a failed check is not retried. */
    private val failedCheckUntil = ConcurrentHashMap<String, Long>()

    private fun activeFingerprint(): String? {
        val app = com.kennyb1201.kbstream.data.addon.AppContextHolder.appContext ?: return null
        val key = AppPreferences.getTorboxApiKey(app)
        if (key.isBlank()) return null
        return torboxKeyFingerprint(key)
    }

    private fun cacheKey(fingerprint: String, hash: String): String = "$fingerprint|$hash"

    /** Forgets every in-memory answer; called when the key changes or clears. */
    fun invalidateCache() {
        cache.clear()
        hosterPatterns = null
    }

    /**
     * Ceiling on the memo, so browsing many titles cannot grow it without
     * bound. Past this the expired entries go first; if that is not enough, the
     * oldest go too, and those hashes are simply re-queried once.
     */
    private const val MAX_CACHE_ENTRIES = 2000

    private fun pruneCache(nowMs: Long) {
        if (cache.size <= MAX_CACHE_ENTRIES) return
        cache.entries.removeIf { nowMs - it.value.atMs >= CACHE_TTL_MS }
        if (cache.size <= MAX_CACHE_ENTRIES) return
        cache.entries
            .sortedBy { it.value.atMs }
            .take(cache.size - MAX_CACHE_ENTRIES)
            .forEach { cache.remove(it.key) }
    }

    /**
     * The subset of [hashes] already known to be cached, with NO network access
     * and no suspension - the part of [checkCached] that costs nothing.
     *
     * Exists so the source list can be badged instantly on a repeat visit and
     * never wait for a debrid round-trip to reach the player (audit P8).
     */
    fun knownCached(hashes: Collection<String?>): Set<String> {
        if (cache.isEmpty()) return emptySet()
        val fp = activeFingerprint() ?: return emptySet()
        val now = System.currentTimeMillis()
        return hashes
            .mapNotNull { it?.trim()?.lowercase() }
            .filter { hash ->
                val entry = cache[cacheKey(fp, hash)] ?: return@filter false
                entry.cached && now - entry.atMs < CACHE_TTL_MS
            }
            .toSet()
    }

    /** File-level cached proof held by the memo for [hashes], without I/O. */
    fun knownCachedFiles(hashes: Collection<String?>): Map<String, List<TorBoxCachedFile>> {
        if (cache.isEmpty()) return emptyMap()
        val fp = activeFingerprint() ?: return emptyMap()
        val now = System.currentTimeMillis()
        val out = HashMap<String, List<TorBoxCachedFile>>()
        hashes.forEach { raw ->
            val hash = raw?.trim()?.lowercase() ?: return@forEach
            val normalized = com.kennyb1201.kbstream.domain.streamengine.StreamDedup.normalizeHash(hash)
            fun fromMemo(candidate: String): Entry? = cache[cacheKey(fp, candidate)]
            val entry = fromMemo(hash)
                ?: normalized?.let { fromMemo(it) }
                ?: hashes.firstNotNullOfOrNull { other ->
                    val otherClean = other?.trim()?.lowercase() ?: return@firstNotNullOfOrNull null
                    if (com.kennyb1201.kbstream.domain.streamengine.StreamDedup
                            .normalizeHash(otherClean) == normalized
                    ) {
                        fromMemo(otherClean)
                    } else {
                        null
                    }
                }
                ?: return@forEach
            if (entry.cached && entry.files.isNotEmpty() && now - entry.atMs < CACHE_TTL_MS) {
                out[hash] = entry.files
            }
        }
        return out
    }

    /**
     * True when this process already holds a FRESH answer for EVERY hash in
     * [hashes] - cached or not (spec round 3, F2).
     *
     * [knownCached] answers "which of these are in the account". This answers
     * the different question a warm asks before it spends a request: "does the
     * memo need asking at all". A list the viewer has already landed on holds
     * an answer for every one of its hashes, and TorBox would answer the same
     * hour from its own one-hour cache - so the batch buys nothing and costs the
     * account's rate limit on every return to the same sources.
     */
    fun answersAll(hashes: Collection<String?>): Boolean {
        if (cache.isEmpty()) return false
        val fp = activeFingerprint() ?: return false
        val cleaned = hashes.mapNotNull { it?.trim()?.lowercase() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return false
        val learnedAt = cleaned.mapNotNull { hash ->
            cache[cacheKey(fp, hash)]?.let { hash to it.atMs }
        }.toMap()
        // The rule itself is [TorBoxWarmRule], so its edge cases are a unit
        // test rather than a reading of this object.
        return TorBoxWarmRule.answersAll(learnedAt, cleaned, System.currentTimeMillis(), CACHE_TTL_MS)
    }

    /**
     * What TorBox says about [hashes]: cached hashes when it ANSWERED, and
     * [TorBoxCachedAnswer.Unavailable] when nothing is known (no key, no hash it
     * could look up, or no batch answered).
     *
     * The distinction is load-bearing for the picker's cached-only filter and
     * invisible to everyone else: the chip pass draws no chip for either, and
     * the resolver plays only what it was told is cached. Carrying an empty set
     * for "could not ask" is what let one failed check look like "none of these
     * are cached yet" (see [TorBoxCachedAnswer]).
     */
    suspend fun checkCached(context: Context, hashes: Collection<String?>): TorBoxCachedAnswer =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) {
                TorBoxTrace.note("${hashes.size} sources · no key, nothing checked")
                return@withContext TorBoxCachedAnswer.Unavailable
            }

            // The same normalization the cached-only filter applies to its rows,
            // so "which hashes did the check look at" and "which rows did it
            // hide" cannot answer differently (see TorBoxCachedOnly).
            val wanted = hashes
                .mapNotNull { TorBoxCachedOnly.lookupHash(it) }
                .toSet()
            if (wanted.isEmpty()) {
                // The answer to "I never see a Cached chip", said in one line:
                // a source with no infohash cannot be looked up at all, and a
                // debrid add-on that has already resolved the torrent hands over
                // a CDN link rather than a hash. A list of those is a chip-less
                // picker with nothing wrong with the key, and this is how a field
                // capture tells that case from a rejected key.
                TorBoxTrace.note("${hashes.size} sources · none carried an infohash")
                return@withContext TorBoxCachedAnswer.Unavailable
            }

            val fp = torboxKeyFingerprint(apiKey)
            val now = System.currentTimeMillis()
            val cooling = wanted.filter { hash ->
                (failedCheckUntil[cacheKey(fp, hash)] ?: 0L) > now
            }
            val toQuery = wanted.filter { hash ->
                if (hash in cooling) return@filter false
                cache[cacheKey(fp, hash)]?.let { now - it.atMs >= CACHE_TTL_MS } ?: true
            }

            // An empty [toQuery] is already an answer: every hash was fresh in
            // the memo. Otherwise only a batch that came back counts, so "every
            // request failed" stays [TorBoxCachedAnswer.Unavailable] and the
            // cached-only filter keeps its hands off the list.
            //
            // Batches run CONCURRENTLY under a small cap (spec F3): past 100
            // hashes the serial loop paid one round trip after another, which is
            // the whole list's latency on a big season. Each batch keeps the
            // semantics it had - an answered batch answers for its own hashes,
            // a failed one stays unmemoized - so one slow batch cannot turn the
            // answer into a failure and one failed batch cannot hide a chip.
            var answered = toQuery.isEmpty() && cooling.isEmpty()
            val stamps = Collections.synchronizedMap(HashMap<String, Boolean>())
            val filesSeen = Collections.synchronizedMap(HashMap<String, List<TorBoxCachedFile>>())
            TorBoxFunnel.checked(toQuery.size)
            val batches = toQuery.chunked(BATCH_SIZE)
            coroutineScope {
                val permits = Semaphore(BATCH_CONCURRENCY)
                batches
                    .map { batch ->
                        async(Dispatchers.IO) {
                            permits.withPermit {
                                // A failed batch is left uncached so the next fetch
                                // can retry it, rather than teaching the memo that
                                // everything is uncached. H4: the failure is
                                // negative-cached for CHECK_FAILED_TTL_MS only,
                                // so a 429 is not hammered on every list paint.
                                runCatchingCancellable { query(apiKey, batch) }
                                    .onFailure {
                                        val until = System.currentTimeMillis() + CHECK_FAILED_TTL_MS
                                        batch.forEach { hash ->
                                            failedCheckUntil[cacheKey(fp, hash)] = until
                                        }
                                        TorBoxTrace.note(
                                            "checkcached failed: ${TorBoxRedaction.scrub(it.message)}"
                                        )
                                    }
                                    .getOrNull()
                                    ?.let { result ->
                                        batch.forEach { hash ->
                                            failedCheckUntil.remove(cacheKey(fp, hash))
                                        }
                                        TorBoxFunnel.cached(result.cached.count { it in batch })
                                        batch.forEach { hash ->
                                            stamps[hash] = hash in result.cached
                                        }
                                        result.filesByHash.forEach { (hash, files) ->
                                            if (hash in batch) filesSeen[hash] = files
                                        }
                                    }
                            }
                        }
                    }
                    .awaitAll()
            }
            if (stamps.isNotEmpty()) {
                // One batch is enough: a partially failed check is ANSWERED for
                // the hashes the other batches resolved, and the failed batch's
                // hashes stay unmemoized so the next fetch asks again (spec §2).
                answered = true
                val stamp = System.currentTimeMillis()
                stamps.forEach { (hash, cached) ->
                    cache[cacheKey(fp, hash)] = Entry(
                        cached = cached,
                        atMs = stamp,
                        files = filesSeen[hash].orEmpty()
                    )
                }
                pruneCache(stamp)
            }

            if (!answered) {
                // Its own line, because this is the case the cached-only filter
                // must NOT act on: nothing was judged, so nothing may be hidden.
                TorBoxTrace.note(
                    "${hashes.size} sources · ${wanted.size} with a hash · no batch answered"
                )
                return@withContext TorBoxCachedAnswer.Unavailable
            }

            val at = System.currentTimeMillis()
            val judgedNow = wanted.filter { hash ->
                val entry = cache[cacheKey(fp, hash)] ?: return@filter false
                at - entry.atMs < CACHE_TTL_MS
            }.toSet()
            val unjudgedNow = wanted - judgedNow
            val cachedNow = judgedNow.filter { hash ->
                cache[cacheKey(fp, hash)]?.cached == true
            }.toSet()
            val filesNow = HashMap<String, List<TorBoxCachedFile>>()
            cachedNow.forEach { hash ->
                val files = cache[cacheKey(fp, hash)]?.files.orEmpty()
                if (files.isNotEmpty()) filesNow[hash] = files
            }
            val partialNote = if (unjudgedNow.isNotEmpty()) {
                " · partial: ${judgedNow.size} judged · ${unjudgedNow.size} unjudged"
            } else {
                ""
            }
            TorBoxTrace.note(
                "${hashes.size} sources · ${wanted.size} with a hash · " +
                    "${cachedNow.size} cached$partialNote"
            )
            TorBoxCachedAnswer.Answered(cachedNow)
                .copy(
                    filesByHash = filesNow,
                    judged = judgedNow,
                    unjudged = unjudgedNow,
                    partial = unjudgedNow.isNotEmpty()
                )
        }

    // private fun query(apiKey: String, hashes: List<String>)
    private suspend fun query(apiKey: String, hashes: List<String>): CachedQueryResult {
        // E3: encode each hash so an add-on-supplied &, # or parameter cannot
        // alter the request's parameters.
        val encoded = hashes.joinToString(",") {
            java.net.URLEncoder.encode(it, "UTF-8")
        }
        val url = "$BASE?hash=$encoded&format=list&list_files=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .build()
        awaitWithRetryInteractive(request).use { response ->
            // A failed batch THROWS so the caller's runCatching leaves it
            // uncached, which is what the comment there intends. Returning
            // emptySet() instead made a 500 indistinguishable from "none of
            // these are cached", so every hash in the batch was stamped
            // cached=false for the full hour TTL and the picker lost its
            // TorBox badges for those titles.
            if (!response.isSuccessful) {
                Log.w(TAG, "checkcached HTTP ${response.code}")
                throw IllegalStateException("checkcached HTTP ${response.code}")
            }
            val body = readBodyCapped(response, "checkcached")
            val envelope = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            val successField = (envelope?.get("success") as? JsonPrimitive)?.content
            if (successField != null && !successField.trim().equals("true", ignoreCase = true)) {
                throw IllegalStateException("checkcached envelope answered failure")
            }
            val rawCached = parseCachedOrNull(body)
                ?: throw IllegalStateException("checkcached body was not the expected shape")
            // E3: base32 and hex spellings of the same hash compare canonical.
            val cached = rawCached.mapTo(mutableSetOf()) { raw ->
                TorBoxCachedOnly.lookupHash(raw) ?: raw.trim().lowercase()
            }
            val files = parseCachedFiles(body).mapKeys { (raw, _) ->
                TorBoxCachedOnly.lookupHash(raw) ?: raw.trim().lowercase()
            }
            return CachedQueryResult(cached, files)
        }
    }

    private data class CachedQueryResult(
        val cached: Set<String>,
        val filesByHash: Map<String, List<TorBoxCachedFile>>
    )

    /**
     * Reads the cached hashes out of a `format=list` response.
     *
     * The documented shape is `{"data": [{"hash": "..."}, ...]}` — only the
     * cached torrents are listed, so presence *is* the answer. The object format
     * (`{"data": {"<hash>": {...}}}`) is handled too, because a caller that ever
     * switches `format` must not silently start reading nothing.
     */
    internal fun parseCached(body: String): Set<String> = parseCachedOrNull(body) ?: emptySet()

    /**
     * The same read, answering NULL for a body that is not the expected shape at
     * all - the answer [query] needs to tell a genuinely empty list from a
     * broken response. [parseCached] keeps its forgiving contract for callers
     * that only want the hashes.
     */
    /**
     * Reads file-level proof from a list_files response. Hashes without a files
     * array are omitted: absence of proof is not proof the file is absent.
     */
    internal fun parseCachedFiles(body: String): Map<String, List<TorBoxCachedFile>> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyMap()
        val out = HashMap<String, List<TorBoxCachedFile>>()
        fun readFiles(obj: JsonObject): List<TorBoxCachedFile>? {
            val arr = obj["files"] as? JsonArray ?: return null
            return arr.mapNotNull { element ->
                val file = element as? JsonObject ?: return@mapNotNull null
                val name = ((file["short_name"] as? JsonPrimitive)?.content
                    ?: (file["name"] as? JsonPrimitive)?.content)
                    ?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val id = ((file["id"] as? JsonPrimitive)?.content
                    ?: (file["id_"] as? JsonPrimitive)?.content)
                    ?.trim()?.toIntOrNull() ?: 0
                val size = (file["size"] as? JsonPrimitive)?.content?.trim()?.toLongOrNull() ?: 0L
                TorBoxCachedFile(id = id, name = name, size = size)
            }
        }
        when (val data = root["data"]) {
            is JsonArray -> data.forEach { element ->
                val obj = element as? JsonObject ?: return@forEach
                val hash = (obj["hash"] as? JsonPrimitive)?.content
                    ?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return@forEach
                readFiles(obj)?.let { out[hash] = it }
            }
            is JsonObject -> data.forEach { (rawHash, value) ->
                val hash = rawHash.trim().lowercase().takeIf { it.isNotBlank() } ?: return@forEach
                val obj = value as? JsonObject ?: return@forEach
                readFiles(obj)?.let { out[hash] = it }
            }
            else -> {}
        }
        return out
    }

    private fun parseCachedOrNull(body: String): Set<String>? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return null
        return when (val data = root["data"]) {
            is JsonArray -> data.mapNotNullTo(mutableSetOf()) { element ->
                ((element as? JsonObject)?.get("hash") as? JsonPrimitive)
                    ?.content?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            }

            is JsonObject -> data.keys.mapTo(mutableSetOf()) { it.trim().lowercase() }

            else -> null
        }
    }

    /** One file inside a [CloudTorrent], as `mylist` lists it. */
    data class CloudFile(val id: Int, val name: String, val size: Long = 0L)

    /**
     * One torrent already in the account's TorBox cloud.
     *
     * [hash] is what lets a resolve find it without downloading the account
     * (see TorBoxResolve.knownTorrent): the row is only useful as a lookup key,
     * so a response that omits it degrades to the old full-list read.
     *
     * [id] and [name] are what the library sync has always needed; the rest was
     * added for the cloud-file picker (see TorBoxCloudPicker), which has to know
     * whether the torrent has finished downloading (a still-downloading file is
     * hidden, never greyed) and which files it holds (the file, not the torrent
     * name, is the authority on the episode).
     *
     * Both new halves are FAIL-SOFT: a response that omits them parses exactly
     * as it did before, with [complete] false and no files, so nothing that does
     * not opt into the feature can break on a shape it does not expect.
     */
    data class CloudTorrent(
        val id: Long,
        val name: String,
        /** The torrent's infohash, lowercase, when the response listed one. */
        val hash: String = "",
        /** True when TorBox reports the download as finished/present. */
        val complete: Boolean = false,
        /** 0..1 as the API reports it, when it says anything. */
        val progress: Double = 0.0,
        /** The torrent's files; empty when the response listed none. */
        val files: List<CloudFile> = emptyList(),
        /** Torrent size in bytes; falls back to the sum of file sizes. */
        val size: Long = 0L,
        /** Raw download_state word, for the management row's state label. */
        val state: String = "",
        /** Parsed created_at, for newest-first ordering across list types. */
        val createdAtMs: Long = 0L
    )

    /** One web download in the account, as `/webdl/mylist` lists it. */
    data class CloudWebDownload(
        val id: Long,
        val name: String,
        val complete: Boolean = false,
        val progress: Double = 0.0,
        val files: List<CloudFile> = emptyList(),
        val size: Long = 0L,
        val state: String = "",
        val createdAtMs: Long = 0L
    )

    /**
     * The account's TorBox torrents (its "My Library"), newest first as the API
     * returns them. Empty without a key, or when the request fails — the same
     * fail-soft contract as [checkCached]. Used by the optional "add TorBox
     * cloud files to Library" sync (see [TorBoxLibrarySync]).
     */
    suspend fun cloudTorrents(context: Context): List<CloudTorrent> =
        cloudTorrentsOrNull(context) ?: emptyList()

    /** Why one cloud list leg could not finish, in diagnostics-safe terms. */
    data class CloudReadFailure(
        val route: String,
        val page: Int,
        val outcome: String,
        val httpCode: Int? = null,
        val pagesAccumulated: Int = 0,
        val bodyBytes: Long = 0L
    ) {
        /** Machine-readable paste phrase: route, page, outcome, counts, bytes. */
        fun label(): String = buildString {
            append("route=").append(route)
            append(" page=").append(page)
            append(" outcome=").append(outcome)
            httpCode?.let { append(" http=").append(it) }
            append(" pages=").append(pagesAccumulated)
            append(" bytes=").append(bodyBytes)
        }

        /** Short leg + reason phrase for the on-screen partial/error line. */
        fun shortLabel(): String = "$route page $page $outcome"
    }

    /** One page-walk answer plus truncation and optional partial failure. */
    data class PageResult<T>(
        val items: List<T>,
        val truncated: Boolean,
        val failure: CloudReadFailure? = null,
        val pagesRead: Int = 0
    )

    internal fun lastCloudFailure(route: String): CloudReadFailure? = lastFailures[route]

    /**
     * [cloudTorrents], with truncation named. NULL means could not ask (no key
     * or a failed first page), never an empty cloud. A later-page failure
     * returns the accumulated pages with [PageResult.truncated] and failure.
     */
    suspend fun cloudTorrentsPage(context: Context): PageResult<CloudTorrent>? =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) {
                lastFailures[ROUTE_TORRENTS] = CloudReadFailure(
                    route = ROUTE_TORRENTS,
                    page = 1,
                    outcome = "no-key"
                )
                return@withContext null
            }
            val page = runCatchingCancellable { queryLibrary(apiKey) }
                .onFailure {
                    Log.w(TAG, "mylist failed: ${it.javaClass.simpleName}")
                    lastFailures[ROUTE_TORRENTS] = failureFromThrowable(
                        route = ROUTE_TORRENTS,
                        page = 1,
                        pagesAccumulated = 0,
                        bodyBytes = 0L,
                        error = it
                    )
                }
                .getOrNull()
            if (page == null) return@withContext null
            page.failure?.let { lastFailures[ROUTE_TORRENTS] = it }
                ?: lastFailures.remove(ROUTE_TORRENTS)
            if (page.failure != null && page.items.isEmpty()) null else page
        }

    /**
     * [cloudTorrents], answering NULL for "could not ask" - no key, or a failed
     * request - instead of the empty list a genuinely empty cloud answers.
     *
     * The distinction exists for [TorBoxCloudCache]: "you have no files" may be
     * cached for the TTL, "the request failed" may not, or one outage would
     * hide the viewer's own cloud files for a quarter hour. Callers that only
     * want the rows keep using [cloudTorrents].
     */
    suspend fun cloudTorrentsOrNull(context: Context): List<CloudTorrent>? =
        cloudTorrentsPage(context)?.items

    /** Web downloads with truncation named; null for no key / a failed first page. */
    suspend fun cloudWebDownloadsPage(context: Context): PageResult<CloudWebDownload>? =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) {
                lastFailures[ROUTE_WEB] = CloudReadFailure(
                    route = ROUTE_WEB,
                    page = 1,
                    outcome = "no-key"
                )
                return@withContext null
            }
            val page = runCatchingCancellable { queryWebDownloads(apiKey) }
                .onFailure {
                    Log.w(TAG, "webdl mylist failed: ${it.javaClass.simpleName}")
                    lastFailures[ROUTE_WEB] = failureFromThrowable(
                        route = ROUTE_WEB,
                        page = 1,
                        pagesAccumulated = 0,
                        bodyBytes = 0L,
                        error = it
                    )
                }
                .getOrNull()
            if (page == null) return@withContext null
            page.failure?.let { lastFailures[ROUTE_WEB] = it }
                ?: lastFailures.remove(ROUTE_WEB)
            if (page.failure != null && page.items.isEmpty()) null else page
        }

    /** The account's web downloads, or null for no key / a failed request. */
    suspend fun cloudWebDownloadsOrNull(context: Context): List<CloudWebDownload>? =
        cloudWebDownloadsPage(context)?.items

    /**
     * E2: whether a live torrent/web item still carries the paint-time identity
     * of [match]: same item name, same hash when both sides state one, same
     * file id and fileName and size when both state one.
     */
    internal fun cloudMatchIdentityMatches(
        match: CloudMatch,
        liveName: String,
        liveHash: String,
        liveFiles: List<CloudFile>
    ): Boolean {
        if (liveName.trim() != match.torrentName.trim()) return false
        if (match.torrentHash.isNotBlank() && liveHash.isNotBlank() &&
            !TorBoxCloudRules.sameHash(match.torrentHash, liveHash)
        ) return false
        val file = liveFiles.firstOrNull { it.id == match.fileId } ?: return false
        if (file.name != match.fileName) return false
        if (match.size > 0L && file.size > 0L && file.size != match.size) return false
        return true
    }

    /** E2: whether a live account item is still the painted [item]. */
    internal fun accountItemIdentityMatches(
        item: TorBoxItem,
        liveName: String,
        liveHash: String,
        liveFiles: List<CloudFile>,
        liveSize: Long,
        liveCreatedAtMs: Long
    ): Boolean {
        if (liveName.trim() != item.name.trim()) return false
        if (item.hash.isNotBlank() && liveHash.isNotBlank() &&
            !TorBoxCloudRules.sameHash(item.hash, liveHash)
        ) return false
        if (item.size > 0L && liveSize > 0L && item.size != liveSize) return false
        if (item.createdAtMs > 0L && liveCreatedAtMs > 0L &&
            item.createdAtMs != liveCreatedAtMs
        ) return false
        if (item.files.isNotEmpty() && liveFiles.isNotEmpty()) {
            val mine = item.files.map { it.id to it.name }.sortedBy { it.first }
            val live = liveFiles.map { it.id to it.name }.sortedBy { it.first }
            if (mine != live) return false
        }
        return true
    }

    /** E2: live verification of a cloud row's paint-time identity before minting. */
    suspend fun verifyCloudMatch(
        context: Context,
        match: CloudMatch,
        apiKeyOverride: String? = null
    ): CloudVerifyResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride ?: AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return@withContext CloudVerifyResult.UNAVAILABLE
        if (match.isWeb) {
            val page = runCatchingCancellable { queryWebDownloads(apiKey) }.getOrNull()
                ?: return@withContext CloudVerifyResult.UNAVAILABLE
            val live = page.items.firstOrNull { it.id == match.torrentId }
                ?: return@withContext if (page.truncated) {
                    CloudVerifyResult.UNAVAILABLE
                } else {
                    CloudVerifyResult.STALE
                }
            return@withContext if (
                cloudMatchIdentityMatches(match, live.name, "", live.files)
            ) {
                CloudVerifyResult.LIVE
            } else {
                CloudVerifyResult.STALE
            }
        }
        val page = runCatchingCancellable { queryLibrary(apiKey) }.getOrNull()
            ?: return@withContext CloudVerifyResult.UNAVAILABLE
        val live = page.items.firstOrNull { it.id == match.torrentId }
            ?: return@withContext if (page.truncated) {
                CloudVerifyResult.UNAVAILABLE
            } else {
                CloudVerifyResult.STALE
            }
        if (cloudMatchIdentityMatches(match, live.name, live.hash, live.files)) {
            CloudVerifyResult.LIVE
        } else {
            CloudVerifyResult.STALE
        }
    }

    /** E2: live verification of an account item before delete. */
    suspend fun verifyAccountItem(
        context: Context,
        item: TorBoxItem,
        apiKeyOverride: String? = null
    ): CloudVerifyResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride ?: AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return@withContext CloudVerifyResult.UNAVAILABLE
        if (item.kind == TorBoxItemKind.WEB) {
            val page = runCatchingCancellable { queryWebDownloads(apiKey) }.getOrNull()
                ?: return@withContext CloudVerifyResult.UNAVAILABLE
            val live = page.items.firstOrNull { it.id == item.id }
                ?: return@withContext if (page.truncated) {
                    CloudVerifyResult.UNAVAILABLE
                } else {
                    CloudVerifyResult.STALE
                }
            return@withContext if (
                accountItemIdentityMatches(
                    item,
                    live.name,
                    "",
                    live.files,
                    live.size,
                    live.createdAtMs
                )
            ) {
                CloudVerifyResult.LIVE
            } else {
                CloudVerifyResult.STALE
            }
        }
        val page = runCatchingCancellable { queryLibrary(apiKey) }.getOrNull()
            ?: return@withContext CloudVerifyResult.UNAVAILABLE
        val live = page.items.firstOrNull { it.id == item.id }
            ?: return@withContext if (page.truncated) {
                CloudVerifyResult.UNAVAILABLE
            } else {
                CloudVerifyResult.STALE
            }
        if (accountItemIdentityMatches(
                item,
                live.name,
                live.hash,
                live.files,
                live.size,
                live.createdAtMs
            )
        ) {
            CloudVerifyResult.LIVE
        } else {
            CloudVerifyResult.STALE
        }
    }

    /**
     * Deletes one torrent or web download (spec F1). One explicit POST, no
     * automatic retry, and never `all: true`. On success the cloud cache, the
     * resolve memo for a torrent's hash, and library-sync state for its title
     * are invalidated so the picker and Library stop offering it at once.
     */
    suspend fun deleteAccountItem(
        context: Context,
        item: TorBoxItem,
        identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context)
    ): TorBoxWriteResult =
        withContext(Dispatchers.IO) {
            identity.createRefusal(context)?.let {
                return@withContext TorBoxWriteResult.Refused(it)
            }
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext TorBoxWriteResult.Refused("NO_KEY")
            // E2: verify the painted item identity against the LIVE item before
            // any delete request. A reused id answers stale and refreshes. The
            // key is pinned to the capture so a mid-verify key switch cannot
            // verify/delete against the incoming account.
            val verify = verifyAccountItem(context, item, apiKey)
            identity.createRefusal(context)?.let {
                return@withContext TorBoxWriteResult.Refused(it)
            }
            when (verify) {
                CloudVerifyResult.STALE -> {
                    TorBoxCloudCache.invalidate()
                    return@withContext TorBoxWriteResult.Refused("STALE_ITEM")
                }
                CloudVerifyResult.UNAVAILABLE ->
                    return@withContext TorBoxWriteResult.Refused("UNVERIFIED")
                CloudVerifyResult.LIVE -> Unit
            }
            val url = if (item.kind == TorBoxItemKind.TORRENT) {
                CONTROL_TORRENT_URL
            } else {
                CONTROL_WEB_URL
            }
            val payload = if (item.kind == TorBoxItemKind.TORRENT) {
                TorBoxManageRules.controlTorrentDeleteBody(item.id)
            } else {
                TorBoxManageRules.controlWebDeleteBody(item.id)
            }
            runCatchingCancellable {
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                awaitPostRetry(
                    request = request,
                    interactive = true,
                    guard = { postIdentityRefusal(context, identity) }
                ).use { response ->
                    val text = readBodyCapped(response, "delete")
                    if (!response.isSuccessful) {
                        val code = TorBoxResolve.errorCodeOf(text)
                            ?: "HTTP ${response.code}"
                        Log.w(TAG, "delete HTTP ${response.code}")
                        if (response.code >= 500) {
                            // D3: a 5xx may have landed before failing. Never
                            // invite a retry against a possibly reused id.
                            TorBoxCloudCache.invalidate()
                            return@use TorBoxWriteResult.Unknown
                        }
                        return@use TorBoxWriteResult.Refused(code)
                    }
                    if (!parseEnvelopeSuccess(text)) {
                        // A success HTTP status with no success envelope may have
                        // deleted the item: answer Unknown and drop every held
                        // list so a landed delete never paints as present.
                        Log.w(TAG, "delete response had no success envelope")
                        TorBoxCloudCache.invalidate()
                        return@use TorBoxWriteResult.Unknown
                    }
                    // D4: remaining derives from a fresh, complete snapshot of
                    // both lists; absent/stale/truncated/partial snapshot is
                    // unknown, never "nothing remains".
                    val remaining = TorBoxCloudCache.deleteRemainingNames(item.kind, item.id)
                    TorBoxCloudCache.invalidate()
                    if (item.kind == TorBoxItemKind.TORRENT && item.hash.isNotBlank()) {
                        TorBoxResolve.forgetHash(context, item.hash)
                    }
                    // D4: drop the deleted item's processed mark in EVERY
                    // profile, not only the ambient one. The exact item id is
                    // safe to forget even when the remaining list is unknown.
                    val markId = if (item.kind == TorBoxItemKind.TORRENT) item.id else -item.id
                    val profiles = (ProfileManager.profileIds(context) +
                        listOfNotNull(identity.profileId)).distinct()
                    profiles.forEach { profileId ->
                        TorBoxCloudStore(context, profileId).forgetProcessed(markId)
                    }
                    if (remaining != null) {
                        TorBoxLibrarySync.forgetDeleted(
                            context = context,
                            removedName = item.name,
                            remainingNames = remaining,
                            removedKind = item.kind.name.lowercase(),
                            removedYear = TorBoxCloudRules.parseName(item.name)?.year
                        )
                    } else {
                        TorBoxTrace.note("delete cleanup deferred: remaining list unknown")
                    }
                    TorBoxWriteResult.Ok
                }
            }.getOrElse { error ->
                if (error is TorBoxPostRefused) {
                    TorBoxTrace.note("delete refused: ${error.code}")
                    return@getOrElse TorBoxWriteResult.Refused(error.code)
                }
                // Cancellation is not an unknown write result (Batch H4): it
                // propagates instead of reporting a landed delete.
                if (error is kotlinx.coroutines.CancellationException) throw error
                // No response arrived after the request was sent: the delete
                // may have landed. Answer Unknown, invalidate the held list and
                // let the next refresh show the truth instead of inviting a retry.
                Log.w(TAG, "delete failed: ${error.javaClass.simpleName}")
                TorBoxCloudCache.invalidate()
                TorBoxWriteResult.Unknown
            }
        }

    /**
     * Probes the account's key against TorBox's own library route, for the
     * VERIFY action beside the key in Settings. Answers (what the account holds,
     * null) when the key works, or (null, why it failed) when it does not - the
     * same shape `MdbListClient.verifyKey` returns, so both settings panes can
     * render it with the code they already have.
     *
     * This exists because the key's two features both fail soft: a rejected key
     * means no Cached chip AND no library rows, with nothing on screen to say
     * so. A probe is the only thing that can tell the viewer which of the two
     * halves is wrong - and the torrent count it answers with doubles as a check
     * that the library side has something to sync at all.
     */
    suspend fun verifyKey(context: Context): Pair<String?, String?> {
        if (AppPreferences.getTorboxApiKey(context).isBlank()) {
            return null to TorBoxCopy.text(
                R.string.torbox_verify_no_key,
                "No key pasted yet"
            )
        }
        return when (val result = checkAccount(context)) {
            is TorBoxAccountResult.Ok ->
                TorBoxAccountRules.verifySummary(result.account) to null
            is TorBoxAccountResult.Rejected -> null to result.message
            is TorBoxAccountResult.Unreachable -> null to TORBOX_UNREACHABLE_LINE
        }
    }

    /**
     * Reads `/user/me` for plan, expiry and cooldown (spec F3).
     *
     * Only the fields in [TorBoxAccount] are parsed. The identity fields in the
     * same response are never read, stored, logged or shown. A good answer is
     * cached per profile under the current key fingerprint. A 401/403 is the
     * key-rejected state and clears the cache; any other failure keeps the last
     * good answer for the status line.
     */
    suspend fun checkAccount(context: Context): TorBoxAccountResult =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) {
                return@withContext TorBoxAccountResult.Unreachable(null)
            }
            runCatchingCancellable {
                val request = Request.Builder()
                    .url(ACCOUNT_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                awaitWithRetry(request).use { response ->
                    when {
                        response.isSuccessful -> {
                            val account = TorBoxAccountRules.parse(
                                readBodyCapped(response, "user/me")
                            )
                            if (account == null) {
                                accountFailure(context, "unreachable")
                            } else {
                                val at = System.currentTimeMillis()
                                AppPreferences.saveTorboxAccountStatus(
                                    context,
                                    CachedTorBoxAccount(account, at)
                                )
                                TorBoxDiagnostics.account(
                                    TorBoxAccountRules.diagnosticLine(account, "ok", at)
                                )
                                TorBoxAccountResult.Ok(account, at)
                            }
                        }
                        response.code == 401 || response.code == 403 -> {
                            AppPreferences.clearTorboxAccountStatus(context)
                            TorBoxDiagnostics.account(
                                TorBoxAccountRules.diagnosticLine(null, "rejected")
                            )
                            TorBoxAccountResult.Rejected()
                        }
                        else -> {
                            Log.w(TAG, "user/me HTTP ${response.code}")
                            accountFailure(context, "unreachable")
                        }
                    }
                }
            }.getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.w(TAG, "user/me failed: ${error.javaClass.simpleName}")
                accountFailure(context, "unreachable")
            }
        }

    /** The one-line Settings status, using the cache when `/user/me` fails. */
    suspend fun accountStatusLine(context: Context): String =
        when (val result = checkAccount(context)) {
            is TorBoxAccountResult.Ok ->
                TorBoxAccountRules.line(result.account, result.fetchedAtMs)
            is TorBoxAccountResult.Rejected -> result.message
            is TorBoxAccountResult.Unreachable ->
                TorBoxAccountRules.failureLine(result.cached)
        }

    private fun accountFailure(
        context: Context,
        check: String
    ): TorBoxAccountResult {
        val cached = AppPreferences.getCachedTorboxAccountStatus(context)
        TorBoxDiagnostics.account(
            TorBoxAccountRules.diagnosticLine(
                cached?.account,
                if (cached != null) "cached" else check
            )
        )
        return TorBoxAccountResult.Unreachable(cached)
    }

    /**
     * Reads a mylist page, checking the envelope first. A body that is not a
     * JSON object, says `success:false`, or has no `data` array is a failure -
     * never an empty cloud.
     */
    /**
     * Batch H4: a 429 waits the bounded Retry-After (or the normal backoff)
     * before the same request is retried. Other codes return immediately.
     */
    private suspend fun awaitWithRetry(request: Request): okhttp3.Response {
        var attempt = 0
        while (true) {
            val response = client.newCall(request).awaitResponse()
            if (response.code != 429 || attempt >= TorBoxBackoff.ATTEMPTS - 1) return response
            val retryAfter = TorBoxBackoff.retryAfterMs(response.header("Retry-After"))
            response.close()
            attempt++
            delay(TorBoxBackoff.delayMs(attempt, retryAfter))
        }
    }

    /**
     * Interactive routes bound Retry-After to seconds; long backoff parks stay
     * on background list routes through [awaitWithRetry].
     */
    /**
     * POST retry with an identity guard inside every attempt (C5): a 429 retry
     * after a profile/key/kids switch must not send the second POST.
     */
    private suspend fun awaitPostRetry(
        request: Request,
        interactive: Boolean,
        guard: () -> String?
    ): okhttp3.Response = TorBoxPostRetry.await(
        maxAttempts = TorBoxBackoff.ATTEMPTS,
        interactive = interactive,
        guard = guard,
        send = { client.newCall(request).awaitResponse() }
    )

    private fun postIdentityRefusal(
        context: Context,
        identity: TorBoxWriteIdentity
    ): String? = identity.createRefusal(context)

    private suspend fun awaitWithRetryInteractive(request: Request): okhttp3.Response {
        var attempt = 0
        while (true) {
            val response = client.newCall(request).awaitResponse()
            if (response.code != 429 || attempt >= TorBoxBackoff.ATTEMPTS - 1) return response
            val retryAfter = TorBoxBackoff.retryAfterMs(
                response.header("Retry-After"),
                maxRetryAfterMs = TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
            )
            response.close()
            attempt++
            delay(
                TorBoxBackoff.delayMs(
                    attempt,
                    retryAfter,
                    TorBoxBackoff.INTERACTIVE_MAX_RETRY_AFTER_MS
                )
            )
        }
    }

    private data class BodyRead(val text: String, val bytes: Long)

    private class CloudBodyReadException(
        val bytesRead: Long,
        val route: String,
        cause: Throwable
    ) : Exception(cause)

    private class CloudReadFailureException(val failure: CloudReadFailure) :
        IllegalStateException(failure.label())

    /**
     * Reads the response body without a guessed byte ceiling. The list walks
     * keep one page in memory at a time and derive later page sizes from the
     * measured page bytes; no route fails on a fixed byte cap.
     */
    private fun readBodyCapped(response: okhttp3.Response, route: String): String =
        readBodyMeasured(response, route).text

    private fun readBodyMeasured(response: okhttp3.Response, route: String): BodyRead {
        val body = response.body ?: return BodyRead("", 0L)
        val input = body.byteStream()
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                out.write(buffer, 0, read)
            }
        } catch (error: java.io.IOException) {
            throw CloudBodyReadException(total, route, error)
        }
        return BodyRead(out.toString("UTF-8"), total)
    }

    private fun cloudDataArray(body: String, route: String): JsonArray {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: throw IllegalStateException("$route body was not a JSON object")
        val success = (root["success"] as? JsonPrimitive)?.content
        if (success != null && !success.trim().equals("true", ignoreCase = true)) {
            throw IllegalStateException("$route envelope answered failure")
        }
        return root["data"] as? JsonArray
            ?: throw IllegalStateException("$route body had no data array")
    }

    private fun envelopeFailure(
        route: String,
        page: Int,
        pagesAccumulated: Int,
        bodyBytes: Long,
        error: IllegalStateException
    ): CloudReadFailure {
        val message = error.message.orEmpty()
        val outcome = when {
            message.contains("not a JSON object") -> "envelope-shape:not-json"
            message.contains("envelope answered failure") -> "envelope-shape:success-false"
            message.contains("no data array") -> "envelope-shape:missing-data"
            else -> "envelope-shape:malformed"
        }
        return CloudReadFailure(
            route = route,
            page = page,
            outcome = outcome,
            pagesAccumulated = pagesAccumulated,
            bodyBytes = bodyBytes
        )
    }

    private fun httpFailure(
        route: String,
        page: Int,
        pagesAccumulated: Int,
        response: okhttp3.Response
    ): CloudReadFailure {
        val bytes = runCatching {
            response.body?.string()?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L
        }.getOrDefault(0L)
        return CloudReadFailure(
            route = route,
            page = page,
            outcome = "http-${response.code}",
            httpCode = response.code,
            pagesAccumulated = pagesAccumulated,
            bodyBytes = bytes
        )
    }

    private fun outcomeForThrowable(error: Throwable): String = when {
        error is java.net.SocketTimeoutException -> "timeout"
        error is java.io.InterruptedIOException ->
            if (error.message?.contains("timeout", ignoreCase = true) == true) {
                "timeout"
            } else {
                "io:${error.javaClass.simpleName}"
            }
        error is java.util.concurrent.TimeoutException -> "timeout"
        else -> "io:${error.javaClass.simpleName}"
    }

    private fun failureFromThrowable(
        route: String,
        page: Int,
        pagesAccumulated: Int,
        bodyBytes: Long,
        error: Throwable
    ): CloudReadFailure {
        if (error is CloudReadFailureException) return error.failure
        if (error is CloudBodyReadException) {
            val cause = error.cause ?: error
            return CloudReadFailure(
                route = error.route,
                page = page,
                outcome = outcomeForThrowable(cause),
                pagesAccumulated = pagesAccumulated,
                bodyBytes = error.bytesRead
            )
        }
        return CloudReadFailure(
            route = route,
            page = page,
            outcome = outcomeForThrowable(error),
            pagesAccumulated = pagesAccumulated,
            bodyBytes = bodyBytes
        )
    }

    /**
     * Next page limit derived from the page just measured: keep later pages
     * near half of the first measured page's bytes, using the measured bytes
     * per row. This is an adaptive memory target, never a failure cap.
     */
    internal fun nextCloudPageLimit(
        currentLimit: Int,
        rawSize: Int,
        pageBytes: Long,
        targetBytes: Long
    ): Int {
        if (currentLimit <= 1 || rawSize <= 0 || pageBytes <= 0L || targetBytes <= 0L) {
            return currentLimit
        }
        val safeRaw = rawSize.toLong()
        val derived = ((targetBytes * safeRaw) / pageBytes)
            .coerceAtLeast(1L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        return minOf(currentLimit, derived)
    }

    private suspend fun queryLibrary(apiKey: String): PageResult<CloudTorrent> {
        val out = mutableListOf<CloudTorrent>()
        val seen = HashSet<Long>()
        var offset = 0
        var pages = 0
        var truncated = false
        var failure: CloudReadFailure? = null
        var pageLimit = PAGE_LIMIT
        var targetBytes: Long? = null
        while (pages < MAX_PAGES) {
            pages++
            val pageNumber = pages
            val requestLimit = pageLimit
            // H4: bypass TorBox's cache on page one only; later pages must
            // not force a fresh upstream read per page.
            val pageQuery = if (offset == 0) {
                "bypass_cache=true&limit=$requestLimit&offset=$offset&files=true"
            } else {
                "limit=$requestLimit&offset=$offset&files=true"
            }
            val request = Request.Builder()
                .url("$MYLIST_URL?$pageQuery")
                .header("Authorization", "Bearer $apiKey")
                .build()
            try {
                val done = awaitWithRetry(request).use { response ->
                    // A failed request and an empty cloud are different facts.
                    if (!response.isSuccessful) {
                        Log.w(TAG, "mylist HTTP ${response.code}")
                        throw CloudReadFailureException(
                            httpFailure(ROUTE_TORRENTS, pageNumber, out.size, response)
                        )
                    }
                    val bodyRead = readBodyMeasured(response, ROUTE_TORRENTS)
                    val data = try {
                        cloudDataArray(bodyRead.text, ROUTE_TORRENTS)
                    } catch (error: IllegalStateException) {
                        throw CloudReadFailureException(
                            envelopeFailure(
                                route = ROUTE_TORRENTS,
                                page = pageNumber,
                                pagesAccumulated = out.size,
                                bodyBytes = bodyRead.bytes,
                                error = error
                            )
                        )
                    }
                    // Termination uses the RAW page size, not the parsed size:
                    // one dropped blank row in a full page must not end the walk.
                    val rawSize = data.size
                    parseCloudTorrentsFromArray(data).forEach { torrent ->
                        if (seen.add(torrent.id)) out += torrent
                    }
                    if (rawSize < requestLimit) return@use true
                    offset += rawSize
                    if (targetBytes == null && bodyRead.bytes > 0L) {
                        targetBytes = (bodyRead.bytes / 2).coerceAtLeast(1L)
                    }
                    pageLimit = nextCloudPageLimit(
                        currentLimit = pageLimit,
                        rawSize = rawSize,
                        pageBytes = bodyRead.bytes,
                        targetBytes = targetBytes ?: bodyRead.bytes
                    )
                    false
                }
                if (done) break
                if (pages == MAX_PAGES) truncated = true
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                failure = failureFromThrowable(
                    route = ROUTE_TORRENTS,
                    page = pageNumber,
                    pagesAccumulated = out.size,
                    bodyBytes = 0L,
                    error = error
                )
                // Later-page failure keeps earlier pages and marks them
                // truncated; a page-one failure leaves no rows for the cache
                // to replace and is handled as a failed leg.
                if (out.isNotEmpty()) truncated = true
                break
            }
        }
        val result = PageResult(out, truncated)
        return result.copy(failure = failure, pagesRead = pages)
    }

    private suspend fun queryWebDownloads(apiKey: String): PageResult<CloudWebDownload> {
        val out = mutableListOf<CloudWebDownload>()
        val seen = HashSet<Long>()
        var offset = 0
        var pages = 0
        var truncated = false
        var failure: CloudReadFailure? = null
        var pageLimit = PAGE_LIMIT
        var targetBytes: Long? = null
        while (pages < MAX_PAGES) {
            pages++
            val pageNumber = pages
            val requestLimit = pageLimit
            val pageQuery = if (offset == 0) {
                "bypass_cache=true&limit=$requestLimit&offset=$offset&files=true"
            } else {
                "limit=$requestLimit&offset=$offset&files=true"
            }
            val request = Request.Builder()
                .url("$WEBLIST_URL?$pageQuery")
                .header("Authorization", "Bearer $apiKey")
                .build()
            try {
                val done = awaitWithRetry(request).use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "webdl mylist HTTP ${response.code}")
                        throw CloudReadFailureException(
                            httpFailure(ROUTE_WEB, pageNumber, out.size, response)
                        )
                    }
                    val bodyRead = readBodyMeasured(response, ROUTE_WEB)
                    val data = try {
                        cloudDataArray(bodyRead.text, "webdl mylist")
                    } catch (error: IllegalStateException) {
                        throw CloudReadFailureException(
                            envelopeFailure(
                                route = ROUTE_WEB,
                                page = pageNumber,
                                pagesAccumulated = out.size,
                                bodyBytes = bodyRead.bytes,
                                error = error
                            )
                        )
                    }
                    val rawSize = data.size
                    parseCloudWebDownloadsFromArray(data).forEach { download ->
                        if (seen.add(download.id)) out += download
                    }
                    if (rawSize < requestLimit) return@use true
                    offset += rawSize
                    if (targetBytes == null && bodyRead.bytes > 0L) {
                        targetBytes = (bodyRead.bytes / 2).coerceAtLeast(1L)
                    }
                    pageLimit = nextCloudPageLimit(
                        currentLimit = pageLimit,
                        rawSize = rawSize,
                        pageBytes = bodyRead.bytes,
                        targetBytes = targetBytes ?: bodyRead.bytes
                    )
                    false
                }
                if (done) break
                if (pages == MAX_PAGES) truncated = true
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                failure = failureFromThrowable(
                    route = ROUTE_WEB,
                    page = pageNumber,
                    pagesAccumulated = out.size,
                    bodyBytes = 0L,
                    error = error
                )
                if (out.isNotEmpty()) truncated = true
                break
            }
        }
        val result = PageResult(out, truncated)
        return result.copy(failure = failure, pagesRead = pages)
    }

    /**
     * Reads the account's torrents out of a `mylist` response. The documented
     * shape is `{"data": [{"id": 1, "name": "..."}]}`; a torrent with a blank
     * name cannot be looked up by title and is dropped here.
     *
     * The completion state and the file list are read beside them (see
     * [CloudTorrent]); both are optional, so a response that carries neither is
     * still a list of ids and names.
     */
    internal fun parseCloudTorrents(body: String): List<CloudTorrent> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return parseCloudTorrentsFromArray(data)
    }

    internal fun parseCloudTorrentsFromArray(data: JsonArray): List<CloudTorrent> {
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val files = parseCloudFiles(obj["files"])
            val size = (obj["size"] as? JsonPrimitive)
                ?.content?.trim()?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: files.sumOf { it.size }
            CloudTorrent(
                id = id,
                name = name,
                hash = (obj["hash"] as? JsonPrimitive)
                    ?.content?.trim()?.lowercase().orEmpty(),
                complete = isCloudComplete(obj),
                progress = (obj["progress"] as? JsonPrimitive)
                    ?.content?.trim()?.toDoubleOrNull() ?: 0.0,
                files = files,
                size = size,
                state = (obj["download_state"] as? JsonPrimitive)?.content?.trim().orEmpty(),
                createdAtMs = TorBoxManageRules.parseTimestamp(
                    (obj["created_at"] as? JsonPrimitive)?.content
                )
            )
        }
    }

    /** Reads `/webdl/mylist`; identity/link fields are never kept. */
    internal fun parseCloudWebDownloads(body: String): List<CloudWebDownload> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return parseCloudWebDownloadsFromArray(data)
    }

    internal fun parseCloudWebDownloadsFromArray(data: JsonArray): List<CloudWebDownload> {
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = ((obj["id"] as? JsonPrimitive)?.content
                ?: (obj["webdl_id"] as? JsonPrimitive)?.content
                ?: (obj["web_id"] as? JsonPrimitive)?.content)
                ?.trim()?.toLongOrNull() ?: return@mapNotNull null
            val files = parseCloudFiles(obj["files"])
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                .ifBlank { files.firstOrNull()?.name.orEmpty() }
                .ifBlank {
                    TorBoxCopy.text(R.string.torbox_web_default_name, "Web download")
                }
            val size = (obj["size"] as? JsonPrimitive)
                ?.content?.trim()?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: files.sumOf { it.size }
            CloudWebDownload(
                id = id,
                name = name,
                complete = isCloudComplete(obj),
                progress = (obj["progress"] as? JsonPrimitive)
                    ?.content?.trim()?.toDoubleOrNull() ?: 0.0,
                files = files,
                size = size,
                state = (obj["download_state"] as? JsonPrimitive)?.content?.trim().orEmpty(),
                createdAtMs = TorBoxManageRules.parseTimestamp(
                    (obj["created_at"] as? JsonPrimitive)?.content
                )
            )
        }
    }

    private fun parseEnvelopeSuccess(body: String): Boolean {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return false
        val success = root["success"] as? JsonPrimitive ?: return false
        return success.content.trim().equals("true", ignoreCase = true)
    }

    /**
     * Whether a `mylist` entry says its download has finished.
     *
     * Three spellings, because TorBox's own payloads have used each: the boolean
     * `download_finished`, a `download_state` word, and `download_present` (the
     * files are on their servers, which is what a play needs). The progress
     * fraction is the fallback. Silence is NOT completeness: a torrent this
     * cannot classify is hidden rather than offered (spec F0e), so a response
     * shape this build does not know degrades to "no cloud rows" instead of a
     * row that cannot play.
     */
    internal fun isCloudComplete(obj: JsonObject): Boolean {
        (obj["download_finished"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase()
            ?.let { if (it == "true" || it == "false") return it == "true" }
        (obj["download_present"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase()
            ?.let { if (it == "true") return true }
        val state = (obj["download_state"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase().orEmpty()
        if (state in COMPLETE_STATES) return true
        if (state.isNotBlank() && state !in PENDING_STATES) return false
        val progress = (obj["progress"] as? JsonPrimitive)
            ?.content?.trim()?.toDoubleOrNull() ?: return false
        return progress >= 1.0
    }

    /** The file entries of a `mylist` row, in the API's own order. */
    private fun parseCloudFiles(element: JsonElement?): List<CloudFile> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { file ->
            val obj = file as? JsonObject ?: return@mapNotNull null
            // `id_` is the SDK's Python-side spelling of the same field (see
            // TorBoxResolve.parseFiles), so both are read.
            val id = (obj["id"] as? JsonPrimitive ?: obj["id_"] as? JsonPrimitive)
                ?.content?.trim()?.toIntOrNull()
                ?: return@mapNotNull null
            // `short_name` is the file's own name without the folder path; the
            // path is what `name` carries on some responses.
            val name = ((obj["short_name"] as? JsonPrimitive)?.content
                ?: (obj["name"] as? JsonPrimitive)?.content)
                ?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            CloudFile(
                id = id,
                name = name,
                size = (obj["size"] as? JsonPrimitive)?.content?.trim()?.toLongOrNull() ?: 0L
            )
        }
    }

    private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    private const val MAX_PAGES = 50

    @Volatile
    private var hosterPatterns: List<String>? = null

    /** Forgets the session hoster cache (tests). */
    internal fun resetWebHosterCacheForTest() {
        hosterPatterns = null
    }

    /**
     * TorBox's supported file hoster regexes, cached for the session (spec F2).
     * Null means the fetch failed or no key is set; submitting a link must still
     * be allowed in that case.
     */
    suspend fun webHosterPatterns(context: Context): List<String>? =
        withContext(Dispatchers.IO) {
            hosterPatterns?.let { return@withContext it }
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext null
            runCatchingCancellable {
                val request = Request.Builder()
                    .url(WEB_HOSTERS_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                awaitWithRetryInteractive(request).use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "webdl hosters HTTP ${response.code}")
                        return@runCatchingCancellable null
                    }
                    val parsed = parseWebHosterPatterns(readBodyCapped(response, "webdl hosters"))
                    if (parsed.isEmpty()) return@runCatchingCancellable null
                    hosterPatterns = parsed
                    parsed
                }
            }.getOrNull()
        }

    internal fun parseWebHosterPatterns(body: String): List<String> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            (obj["regex"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
    }

    /**
     * Adds one web download from [link] (spec F2). One explicit POST, no auto
     * retry. Refusal keeps the dialog open and returns TorBox's sanitized error
     * code; a timeout/IO failure returns [TorBoxWriteResult.Unknown] because the
     * outcome is unknown and a duplicate would burn an account slot.
     */
    suspend fun createWebDownload(
        context: Context,
        link: String,
        identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context)
    ): TorBoxWriteResult =
        withContext(Dispatchers.IO) {
            if (!identity.matchesKey(context)) return@withContext TorBoxWriteResult.Refused("KEY_CHANGED")
            if (!identity.matchesProfile(context)) return@withContext TorBoxWriteResult.Refused("PROFILE_CHANGED")
            // C8: stored/live identity mismatch is reported separately from kids.
            TorBoxResolve.profileMismatchRefusal(context)?.let {
                return@withContext TorBoxWriteResult.Refused(it)
            }
            // C2: web-download adds are an account-write door too; kids never add.
            if (TorBoxResolve.isKidsProfile(context)) {
                return@withContext TorBoxWriteResult.Refused("KIDS_PROFILE")
            }
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext TorBoxWriteResult.Refused("NO_KEY")
            val clean = link.trim()
            if (TorBoxWebRules.isOverlong(clean)) {
                return@withContext TorBoxWriteResult.Refused("LINK_TOO_LONG")
            }
            if (!TorBoxWebRules.isValidUrl(clean)) {
                return@withContext TorBoxWriteResult.Refused("INVALID_URL")
            }
            // G3: duplicate / quota prechecks before spending a slot.
            val existingPage = cloudWebDownloadsPage(context)
                ?: return@withContext TorBoxWriteResult.Refused("CHECK_FAILED")
            TorBoxWebRules.findExistingWebDownload(existingPage.items, clean)?.let { existing ->
                return@withContext TorBoxWriteResult.Refused(
                    "ALREADY_PRESENT",
                    existingName = existing.name,
                    existingId = existing.id
                )
            }
            val account = AppPreferences.getCachedTorboxAccountStatus(context)?.account
            val accountNow = System.currentTimeMillis()
            if (account?.cooldownUntil?.let { it > accountNow } == true) {
                return@withContext TorBoxWriteResult.Refused("COOLDOWN_LIMIT")
            }
            val slotsUsed = account?.slotsUsed
            val slotsTotal = account?.slotsTotal
            if (slotsUsed != null && slotsTotal != null && slotsUsed >= slotsTotal) {
                return@withContext TorBoxWriteResult.Refused("SLOT_LIMIT")
            }
            val storageUsed = account?.storageUsed
            val storageTotal = account?.storageTotal
            if (storageUsed != null && storageTotal != null &&
                storageTotal > 0L && storageUsed >= storageTotal
            ) {
                return@withContext TorBoxWriteResult.Refused("STORAGE_FULL")
            }
            val bandwidthUsed = account?.bandwidthUsed
            val bandwidthTotal = account?.bandwidthTotal
            if (bandwidthUsed != null && bandwidthTotal != null &&
                bandwidthTotal > 0L && bandwidthUsed >= bandwidthTotal
            ) {
                return@withContext TorBoxWriteResult.Refused("BANDWIDTH_LIMIT")
            }
            val refusal = identity.createRefusal(context)
            if (refusal != null) {
                return@withContext TorBoxWriteResult.Refused(refusal)
            }
            val form = FormBody.Builder().add("link", clean).build()
            runCatchingCancellable {
                val request = Request.Builder()
                    .url(CREATE_WEB_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .post(form)
                    .build()
                awaitPostRetry(
                    request = request,
                    interactive = false,
                    guard = { identity.createRefusal(context) }
                ).use { response ->
                    val text = readBodyCapped(response, "createwebdownload")
                    if (!response.isSuccessful) {
                        if (response.code >= 500) {
                            // The server may have accepted before failing: the
                            // outcome is Unknown; drop held lists and re-check
                            // presence so the landed item is named instead of
                            // inviting a second duplicate submit. A miss stays
                            // fail-closed Unknown, never a pretend failure/ok.
                            TorBoxCloudCache.invalidate()
                            val landed = recheckWebPresence(context, clean, identity)
                            if (landed != null) {
                                TorBoxWriteResult.Refused(
                                    "ALREADY_PRESENT",
                                    existingName = landed.name,
                                    existingId = landed.id
                                )
                            } else {
                                TorBoxWriteResult.Unknown
                            }
                        } else {
                            val rawCode = TorBoxResolve.errorCodeOf(text)
                                ?: "HTTP ${response.code}"
                            Log.w(TAG, "createwebdownload HTTP ${response.code}")
                            if (rawCode == "DUPLICATE_ITEM" || rawCode == "ALREADY_PRESENT") {
                                val existing = recheckWebPresence(context, clean, identity)
                                TorBoxWriteResult.Refused(
                                    "ALREADY_PRESENT",
                                    existingName = existing?.name,
                                    existingId = existing?.id
                                )
                            } else {
                                TorBoxWriteResult.Refused(rawCode)
                            }
                        }
                    } else if (!parseEnvelopeSuccess(text)) {
                        TorBoxCloudCache.invalidate()
                        val landed = recheckWebPresence(context, clean, identity)
                        if (landed != null) {
                            TorBoxWriteResult.Refused(
                                "ALREADY_PRESENT",
                                existingName = landed.name,
                                existingId = landed.id
                            )
                        } else {
                            TorBoxWriteResult.Unknown
                        }
                    } else {
                        TorBoxCloudCache.invalidate()
                        val guard = identity.createRefusal(context)
                        if (guard != null) {
                            TorBoxWriteResult.Refused(guard)
                        } else {
                            TorBoxWriteResult.Ok
                        }
                    }
                }
            }.getOrElse { error ->
                if (error is TorBoxPostRefused) {
                    TorBoxTrace.note("createwebdownload refused: ${error.code}")
                    return@getOrElse TorBoxWriteResult.Refused(error.code)
                }
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.w(TAG, "createwebdownload failed: ${error.javaClass.simpleName}")
                TorBoxCloudCache.invalidate()
                val landed = recheckWebPresence(context, clean, identity)
                if (landed != null) {
                    TorBoxWriteResult.Refused(
                        "ALREADY_PRESENT",
                        existingName = landed.name,
                        existingId = landed.id
                    )
                } else {
                    TorBoxWriteResult.Unknown
                }
            }
        }

    /** G3: the account item a possibly-accepted web add landed as, if any. */
    suspend fun recheckWebPresence(
        context: Context,
        link: String,
        identity: TorBoxWriteIdentity? = null
    ): CloudWebDownload? =
        withContext(Dispatchers.IO) {
            if (identity != null &&
                (!identity.matchesKey(context) || !identity.matchesProfile(context))
            ) return@withContext null
            cloudWebDownloadsPage(context)?.items?.let { items ->
                TorBoxWebRules.findExistingWebDownload(items, link)
            }
        }

    /**
     * D2: adds a cached hash after the viewer accepted the press-time offer.
     * Uses the same validation, duplicate and quota prechecks as the magnet
     * door, and pins the profile/key captured before the offer.
     */
    suspend fun createTorrentByHash(
        context: Context,
        hash: String,
        identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context),
        cachedOnly: Boolean = true
    ): TorBoxWriteResult {
        val normalized = TorBoxResolve.normalizedHash(hash)
            ?: return TorBoxWriteResult.Refused("INVALID_HASH")
        // The shared createTorrent door rechecks key, profile and the kids
        // term in that order before any request or precheck writes.
        // Automatic create-first is cached-only (add_only_if_cached=true). A
        // consented offer accept sends cachedOnly=false: a REAL true add, with
        // no cached-only field, so an uncached torrent is genuinely added.
        return createTorrent(context, normalized, identity) { builder ->
            builder.addFormDataPart("magnet", "magnet:?xt=urn:btih:$normalized")
            if (cachedOnly) builder.addFormDataPart("add_only_if_cached", "true")
        }
    }

    /** G4: validates a magnet and adds it to the account with the same prechecks. */
    suspend fun createTorrentFromMagnet(
        context: Context,
        magnet: String,
        identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context)
    ): TorBoxWriteResult {
        val clean = magnet.trim()
        if (clean.length > TorBoxWebRules.MAX_MAGNET_LENGTH) {
            return TorBoxWriteResult.Refused("MAGNET_TOO_LONG")
        }
        val hash = TorBoxResolve.normalizedMagnetHash(clean)
            ?: return TorBoxWriteResult.Refused("INVALID_HASH")
        // E3: send the canonical magnet built from the validated v1 hash; any
        // extra addon magnet parameters cannot alter the request.
        return createTorrent(context, hash, identity) { builder ->
            builder.addFormDataPart("magnet", "magnet:?xt=urn:btih:$hash")
        }
    }

    /** G4: adds an uploaded .torrent file after validation/prechecks. */
    suspend fun createTorrentFromFile(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        identity: TorBoxWriteIdentity = TorBoxWriteIdentity.capture(context)
    ): TorBoxWriteResult {
        if (bytes.isEmpty() || bytes.size > TorBoxWebRules.MAX_TORRENT_FILE_BYTES) {
            return TorBoxWriteResult.Refused("INVALID_TORRENT_FILE")
        }
        // G4/E3: validate the .torrent's infohash before any request, then use
        // the same duplicate/quota/Unknown discipline as a magnet link.
        val hash = TorBoxWebRules.torrentFileHash(bytes)
            ?: return TorBoxWriteResult.Refused("INVALID_TORRENT_FILE")
        return createTorrent(context, expectedHash = hash, identity = identity) { builder ->
            builder.addFormDataPart(
                "file",
                fileName.take(120).ifBlank {
                    TorBoxCopy.text(R.string.torbox_magnet_upload_name, "upload.torrent")
                },
                bytes.toRequestBody("application/x-bittorrent".toMediaType())
            )
        }
    }

    private suspend fun createTorrent(
        context: Context,
        expectedHash: String?,
        identity: TorBoxWriteIdentity,
        bodyPart: (MultipartBody.Builder) -> Unit
    ): TorBoxWriteResult = withContext(Dispatchers.IO) {
        if (!identity.matchesKey(context)) return@withContext TorBoxWriteResult.Refused("KEY_CHANGED")
        if (!identity.matchesProfile(context)) return@withContext TorBoxWriteResult.Refused("PROFILE_CHANGED")
        // C8: stored/live identity mismatch is reported separately from kids.
        TorBoxResolve.profileMismatchRefusal(context)?.let {
            return@withContext TorBoxWriteResult.Refused(it)
        }
        // C2: every torrent add door (hash, magnet, file) refuses kids profiles.
        if (TorBoxResolve.isKidsProfile(context)) {
            return@withContext TorBoxWriteResult.Refused("KIDS_PROFILE")
        }
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return@withContext TorBoxWriteResult.Refused("NO_KEY")
        if (expectedHash != null) {
            // Press-hang: duplicate precheck trusts the fresh snapshot only.
            // Never download the whole account just to ask whether a create is
            // needed; create itself is the authority and TorBox dedupes.
            val existing = TorBoxCloudCache.snapshotFor(apiKey)
                ?.let { rows -> TorBoxWebRules.findExistingTorrent(rows, expectedHash) }
            if (existing != null) {
                return@withContext TorBoxWriteResult.Refused(
                    "ALREADY_PRESENT",
                    existingName = existing.name,
                    existingId = existing.id
                )
            }
        }
        val account = AppPreferences.getCachedTorboxAccountStatus(context)?.account
        val accountNow = System.currentTimeMillis()
        if (account?.cooldownUntil?.let { it > accountNow } == true) {
            return@withContext TorBoxWriteResult.Refused("COOLDOWN_LIMIT")
        }
        val slotsUsed = account?.slotsUsed
        val slotsTotal = account?.slotsTotal
        if (slotsUsed != null && slotsTotal != null && slotsUsed >= slotsTotal) {
            return@withContext TorBoxWriteResult.Refused("SLOT_LIMIT")
        }
        val storageUsed = account?.storageUsed
        val storageTotal = account?.storageTotal
        if (storageUsed != null && storageTotal != null &&
            storageTotal > 0L && storageUsed >= storageTotal
        ) {
            return@withContext TorBoxWriteResult.Refused("STORAGE_FULL")
        }
        val bandwidthUsed = account?.bandwidthUsed
        val bandwidthTotal = account?.bandwidthTotal
        if (bandwidthUsed != null && bandwidthTotal != null &&
            bandwidthTotal > 0L && bandwidthUsed >= bandwidthTotal
        ) {
            return@withContext TorBoxWriteResult.Refused("BANDWIDTH_LIMIT")
        }
        val refusal = identity.createRefusal(context)
        if (refusal != null) return@withContext TorBoxWriteResult.Refused(refusal)
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            bodyPart(this)
            addFormDataPart("seed", "3")
        }.build()
        var createdId: Long? = null
        val result = runCatchingCancellable {
            val request = Request.Builder()
                .url(CREATE_TORRENT_URL)
                .header("Authorization", "Bearer $apiKey")
                .post(multipart)
                .build()
            awaitPostRetry(
                request = request,
                interactive = true,
                guard = { identity.createRefusal(context) }
            ).use { response ->
                val text = readBodyCapped(response, "createtorrent")
                when {
                    !response.isSuccessful && response.code >= 500 -> {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Unknown
                    }
                    !response.isSuccessful -> {
                        val code = TorBoxResolve.errorCodeOf(text)
                            ?: if (response.code == 409) "NOT_CACHED" else "HTTP ${response.code}"
                        if (code == "DUPLICATE_ITEM" || code == "ALREADY_PRESENT") {
                            val existing = if (expectedHash != null) {
                                recheckTorrentPresence(context, expectedHash, identity)
                            } else {
                                null
                            }
                            TorBoxWriteResult.Refused(
                                "ALREADY_PRESENT",
                                existingName = existing?.name,
                                existingId = existing?.id
                            )
                        } else {
                            TorBoxWriteResult.Refused(code)
                        }
                    }
                    !parseEnvelopeSuccess(text) -> {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Unknown
                    }
                    else -> {
                        TorBoxCloudCache.invalidate()
                        createdId = TorBoxResolve.parseCreatedTorrentId(text)
                        TorBoxWriteResult.Ok
                    }
                }
            }
        }.getOrElse { error ->
            if (error is TorBoxPostRefused) {
                TorBoxTrace.note("createtorrent refused: ${error.code}")
                return@getOrElse TorBoxWriteResult.Refused(error.code)
            }
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "createtorrent failed: ${error.javaClass.simpleName}")
            TorBoxCloudCache.invalidate()
            TorBoxWriteResult.Unknown
        }
        // C3: an Unknown outcome is rechecked ONCE through the bounded hydrate
        // (8 pages / 8s account walk inside a 12s ceiling). If the owned row
        // is found, report ALREADY_PRESENT with its id; if not, stay Unknown
        // (fail-closed) instead of pretending the add failed or inviting a
        // duplicate create on the next press.
        var recoveredFromUnknown = false
        val postGuard = identity.createRefusal(context)
        val finalResult = if (postGuard != null) {
            TorBoxWriteResult.Refused(postGuard)
        } else if (expectedHash != null &&
            result is TorBoxWriteResult.Unknown
        ) {
            val found = TorBoxResolve.hydrateExistingTorrent(
                context, expectedHash, identity.profileId, apiKey
            )
            if (found != null) {
                recoveredFromUnknown = true
                TorBoxWriteResult.Refused(
                    "ALREADY_PRESENT",
                    existingName = found.displayName(),
                    existingId = found.id
                )
            } else {
                TorBoxWriteResult.Unknown
            }
        } else {
            result
        }
        // C2: hydrate the memo for a created OR already-present torrent, so an
        // accepted offer resolves from the owned account row instead of
        // creating again in a loop. Profile/key are pinned to the capture that
        // started the create; a mid-flight switch must not file it elsewhere.
        val hydrateId = when (val done = finalResult) {
            is TorBoxWriteResult.Ok -> createdId
            is TorBoxWriteResult.Refused ->
                if (done.code == "ALREADY_PRESENT") done.existingId else null
            else -> null
        }
        if (expectedHash != null && !recoveredFromUnknown && hydrateId != null) {
            TorBoxResolve.rememberCreatedTorrent(
                context, expectedHash, hydrateId, identity.profileId, apiKey
            )
        } else if (expectedHash != null && !recoveredFromUnknown &&
            (finalResult is TorBoxWriteResult.Ok ||
                (finalResult is TorBoxWriteResult.Refused &&
                    finalResult.code == "ALREADY_PRESENT"))
        ) {
            // C2: the account holds it but the id was not in the snapshot yet.
            // Hydrate from one bounded lookup so the next resolve reads the
            // owned row instead of offering a second add in a loop.
            TorBoxResolve.hydrateExistingTorrent(
                context, expectedHash, identity.profileId, apiKey
            )
        }
        finalResult
    }

    /**
     * G4: the account torrent a possibly-accepted magnet/file add landed as.
     * Press-hang: read the fresh snapshot only; never paginate the whole
     * account for one hash. A snapshot miss leaves the outcome Unknown/Refused
     * without turning a create into a two-minute walk.
     */
    suspend fun recheckTorrentPresence(
        context: Context,
        hash: String,
        identity: TorBoxWriteIdentity? = null
    ): CloudTorrent? =
        withContext(Dispatchers.IO) {
            if (identity != null &&
                (!identity.matchesKey(context) || !identity.matchesProfile(context))
            ) return@withContext null
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext null
            TorBoxCloudCache.snapshotFor(apiKey)
                ?.let { rows -> TorBoxWebRules.findExistingTorrent(rows, hash) }
                ?.let { found ->
                    CloudTorrent(
                        id = found.id,
                        name = found.name,
                        hash = found.hash,
                        complete = found.complete,
                        progress = found.progress,
                        files = found.files,
                        size = found.size,
                        state = found.state,
                        createdAtMs = found.createdAtMs
                    )
                }
                ?.let { return@withContext it }
            val profileId = identity?.profileId ?: ProfileStorage.activeProfileId(context)
            val found = TorBoxResolve.hydrateExistingTorrent(
                context, hash, profileId, apiKey
            ) ?: return@withContext null
            CloudTorrent(
                id = found.id,
                name = found.displayName(),
                hash = hash.trim().lowercase(),
                complete = true,
                files = found.files.map { CloudFile(it.id, it.name, it.size) },
                size = found.files.sumOf { it.size }
            )
        }

    /** `download_state` words that mean the files are ready to stream. */
    private val COMPLETE_STATES = setOf("completed", "complete", "cached", "finished", "uploaded")

    /** `download_state` words that mean it is still working, whatever it says. */
    private val PENDING_STATES = setOf(
        "downloading", "uploading", "queued", "pending", "stalled", "metaDL".lowercase(),
        "checking", "paused", "error"
    )

}
