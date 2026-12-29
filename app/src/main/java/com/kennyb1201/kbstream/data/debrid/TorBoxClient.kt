package com.kennyb1201.kbstream.data.debrid

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.network.BaseHttpClient
import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import com.kennyb1201.kbstream.data.reporting.TorBoxFunnel
import com.kennyb1201.kbstream.data.reporting.TorBoxTrace
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
            val toQuery = wanted.filter { hash ->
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
            var answered = toQuery.isEmpty()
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
                                // everything is uncached.
                                runCatching { query(apiKey, batch) }
                                    .onFailure {
                                        TorBoxTrace.note("checkcached failed: ${it.message}")
                                    }
                                    .getOrNull()
                                    ?.let { result ->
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
            val cachedNow = wanted.filter { hash ->
                val entry = cache[cacheKey(fp, hash)] ?: return@filter false
                entry.cached && at - entry.atMs < CACHE_TTL_MS
            }.toSet()
            val filesNow = HashMap<String, List<TorBoxCachedFile>>()
            cachedNow.forEach { hash ->
                val files = cache[cacheKey(fp, hash)]?.files.orEmpty()
                if (files.isNotEmpty()) filesNow[hash] = files
            }
            TorBoxTrace.note(
                "${hashes.size} sources · ${wanted.size} with a hash · " +
                    "${cachedNow.size} cached"
            )
            TorBoxCachedAnswer.Answered(cachedNow).copy(filesByHash = filesNow)
        }

    private fun query(apiKey: String, hashes: List<String>): CachedQueryResult {
        val url = "$BASE?hash=${hashes.joinToString(",")}&format=list&list_files=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .build()
        client.newCall(request).execute().use { response ->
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
            val body = response.body?.string().orEmpty()
            val envelope = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            val successField = (envelope?.get("success") as? JsonPrimitive)?.content
            if (successField != null && !successField.trim().equals("true", ignoreCase = true)) {
                throw IllegalStateException("checkcached envelope answered failure")
            }
            val cached = parseCachedOrNull(body)
                ?: throw IllegalStateException("checkcached body was not the expected shape")
            return CachedQueryResult(cached, parseCachedFiles(body))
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

    /** One page-walk answer plus whether the page cap cut it short. */
    data class PageResult<T>(val items: List<T>, val truncated: Boolean)

    /**
     * [cloudTorrents], with truncation named. NULL means could not ask (no key,
     * failed request or bad envelope), never an empty cloud.
     */
    suspend fun cloudTorrentsPage(context: Context): PageResult<CloudTorrent>? =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext null
            runCatching { queryLibrary(apiKey) }
                .onFailure { Log.w(TAG, "mylist failed: ${it.javaClass.simpleName}") }
                .getOrNull()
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

    /** Web downloads with truncation named; null for no key / a failed request. */
    suspend fun cloudWebDownloadsPage(context: Context): PageResult<CloudWebDownload>? =
        withContext(Dispatchers.IO) {
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext null
            runCatching { queryWebDownloads(apiKey) }
                .onFailure { Log.w(TAG, "webdl mylist failed: ${it.javaClass.simpleName}") }
                .getOrNull()
        }

    /** The account's web downloads, or null for no key / a failed request. */
    suspend fun cloudWebDownloadsOrNull(context: Context): List<CloudWebDownload>? =
        cloudWebDownloadsPage(context)?.items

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
            if (!identity.matchesKey(context)) return@withContext TorBoxWriteResult.Refused("KEY_CHANGED")
            if (!identity.matchesProfile(context)) return@withContext TorBoxWriteResult.Refused("PROFILE_CHANGED")
            val apiKey = AppPreferences.getTorboxApiKey(context)
            if (apiKey.isBlank()) return@withContext TorBoxWriteResult.Refused("NO_KEY")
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
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val code = TorBoxResolve.errorCodeOf(text)
                            ?: "HTTP ${response.code}"
                        Log.w(TAG, "delete HTTP ${response.code}")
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
                    val remaining = TorBoxCloudCache.snapshot()
                        .orEmpty()
                        .filterNot { item.kind == TorBoxItemKind.TORRENT && it.id == item.id }
                        .map { it.name } +
                        TorBoxCloudCache.snapshotWebDownloads()
                            .orEmpty()
                            .filterNot { item.kind == TorBoxItemKind.WEB && it.id == item.id }
                            .map { it.name }
                    TorBoxCloudCache.invalidate()
                    if (item.kind == TorBoxItemKind.TORRENT && item.hash.isNotBlank()) {
                        TorBoxResolve.forgetHash(context, item.hash)
                    }
                    // Local cleanup belongs to the profile captured at press
                    // time, never to an incoming profile after a mid-flight switch.
                    TorBoxCloudStore(context, identity.profileId).forgetProcessed(
                        if (item.kind == TorBoxItemKind.TORRENT) item.id else -item.id
                    )
                    TorBoxLibrarySync.forgetDeleted(
                        context = context,
                        removedName = item.name,
                        remainingNames = remaining,
                        removedKind = item.kind.name.lowercase(),
                        removedYear = TorBoxCloudRules.parseName(item.name)?.year
                    )
                    TorBoxWriteResult.Ok
                }
            }.getOrElse { error ->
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
            return null to "No key pasted yet"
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
            runCatching {
                val request = Request.Builder()
                    .url(ACCOUNT_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val account = TorBoxAccountRules.parse(
                                response.body?.string().orEmpty()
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

    private fun queryLibrary(apiKey: String): PageResult<CloudTorrent> {
        val out = mutableListOf<CloudTorrent>()
        val seen = HashSet<Long>()
        var offset = 0
        var pages = 0
        var truncated = false
        while (pages < MAX_PAGES) {
            pages++
            // The documented query parameter is bypass_cache (snake_case): the
            // old camelCase spelling was silently ignored and rode TorBox's
            // 600 s cache.
            val request = Request.Builder()
                .url("$MYLIST_URL?bypass_cache=true&limit=$PAGE_LIMIT&offset=$offset&files=true")
                .header("Authorization", "Bearer $apiKey")
                .build()
            val done = client.newCall(request).execute().use { response ->
                // Throws rather than answering empty: a failed request and an
                // empty cloud are different facts, and [cloudTorrentsOrNull]
                // is what the cloud-file cache reads to tell them apart.
                if (!response.isSuccessful) {
                    Log.w(TAG, "mylist HTTP ${response.code}")
                    throw IllegalStateException("mylist HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val data = cloudDataArray(body, "mylist")
                // Termination uses the RAW page size, not the parsed size: one
                // dropped blank row in a full page must not end the walk.
                val rawSize = data.size
                parseCloudTorrentsFromArray(data).forEach { torrent ->
                    if (seen.add(torrent.id)) out += torrent
                }
                if (rawSize < PAGE_LIMIT) return@use true
                offset += rawSize
                false
            }
            if (done) break
            if (pages == MAX_PAGES) truncated = true
        }
        return PageResult(out, truncated)
    }

    private fun queryWebDownloads(apiKey: String): PageResult<CloudWebDownload> {
        val out = mutableListOf<CloudWebDownload>()
        val seen = HashSet<Long>()
        var offset = 0
        var pages = 0
        var truncated = false
        while (pages < MAX_PAGES) {
            pages++
            val request = Request.Builder()
                .url("$WEBLIST_URL?bypass_cache=true&limit=$PAGE_LIMIT&offset=$offset&files=true")
                .header("Authorization", "Bearer $apiKey")
                .build()
            val done = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "webdl mylist HTTP ${response.code}")
                    throw IllegalStateException("webdl mylist HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val data = cloudDataArray(body, "webdl mylist")
                val rawSize = data.size
                parseCloudWebDownloadsFromArray(data).forEach { download ->
                    if (seen.add(download.id)) out += download
                }
                if (rawSize < PAGE_LIMIT) return@use true
                offset += rawSize
                false
            }
            if (done) break
            if (pages == MAX_PAGES) truncated = true
        }
        return PageResult(out, truncated)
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
                .ifBlank { "Web download" }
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
            runCatching {
                val request = Request.Builder()
                    .url(WEB_HOSTERS_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "webdl hosters HTTP ${response.code}")
                        return@runCatching null
                    }
                    val parsed = parseWebHosterPatterns(response.body?.string().orEmpty())
                    if (parsed.isEmpty()) return@runCatching null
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
    suspend fun createWebDownload(context: Context, link: String): TorBoxWriteResult =
        withContext(Dispatchers.IO) {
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
            val existingNames = cloudWebDownloadsPage(context)?.items?.map { it.name }.orEmpty()
            val fileName = runCatching {
                java.net.URI(clean).path?.substringAfterLast('/')
            }.getOrNull().orEmpty()
            if (fileName.isNotBlank() && existingNames.any {
                    it.equals(fileName, ignoreCase = true) || it.contains(fileName, ignoreCase = true)
                }
            ) {
                return@withContext TorBoxWriteResult.Refused("ALREADY_PRESENT")
            }
            val account = AppPreferences.getCachedTorboxAccountStatus(context)?.account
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
            val form = FormBody.Builder().add("link", clean).build()
            runCatching {
                val request = Request.Builder()
                    .url(CREATE_WEB_URL)
                    .header("Authorization", "Bearer $apiKey")
                    .post(form)
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (response.code >= 500) {
                            // The server may have accepted before failing: the
                            // outcome is Unknown; drop held lists so a refresh
                            // can show the landed item instead of inviting a
                            // second duplicate submit.
                            TorBoxCloudCache.invalidate()
                            TorBoxWriteResult.Unknown
                        } else {
                            val code = TorBoxResolve.errorCodeOf(text)
                                ?: "HTTP ${response.code}"
                            Log.w(TAG, "createwebdownload HTTP ${response.code}")
                            TorBoxWriteResult.Refused(code)
                        }
                    } else if (!parseEnvelopeSuccess(text)) {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Unknown
                    } else {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Ok
                    }
                }
            }.getOrElse { error ->
                Log.w(TAG, "createwebdownload failed: ${error.javaClass.simpleName}")
                TorBoxCloudCache.invalidate()
                TorBoxWriteResult.Unknown
            }
        }

    /** G4: validates a magnet and adds it to the account with the same prechecks. */
    suspend fun createTorrentFromMagnet(context: Context, magnet: String): TorBoxWriteResult {
        val clean = magnet.trim()
        if (clean.length > TorBoxWebRules.MAX_MAGNET_LENGTH) {
            return TorBoxWriteResult.Refused("MAGNET_TOO_LONG")
        }
        val hash = TorBoxResolve.normalizedMagnetHash(clean)
            ?: return TorBoxWriteResult.Refused("INVALID_HASH")
        return createTorrent(context, hash) { builder ->
            builder.addFormDataPart("magnet", clean)
        }
    }

    /** G4: adds an uploaded .torrent file after validation/prechecks. */
    suspend fun createTorrentFromFile(
        context: Context,
        fileName: String,
        bytes: ByteArray
    ): TorBoxWriteResult {
        if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) {
            return TorBoxWriteResult.Refused("INVALID_TORRENT_FILE")
        }
        return createTorrent(context, expectedHash = null) { builder ->
            builder.addFormDataPart(
                "file",
                fileName.take(120).ifBlank { "upload.torrent" },
                bytes.toRequestBody("application/x-bittorrent".toMediaType())
            )
        }
    }

    private suspend fun createTorrent(
        context: Context,
        expectedHash: String?,
        bodyPart: (MultipartBody.Builder) -> Unit
    ): TorBoxWriteResult = withContext(Dispatchers.IO) {
        val apiKey = AppPreferences.getTorboxApiKey(context)
        if (apiKey.isBlank()) return@withContext TorBoxWriteResult.Refused("NO_KEY")
        if (expectedHash != null) {
            val existing = cloudTorrentsPage(context)?.items.orEmpty()
            if (existing.any { torrent ->
                    TorBoxResolve.normalizedHash(torrent.hash) == expectedHash
                }
            ) {
                return@withContext TorBoxWriteResult.Refused("ALREADY_PRESENT")
            }
        }
        val account = AppPreferences.getCachedTorboxAccountStatus(context)?.account
        val slotsUsed = account?.slotsUsed
        val slotsTotal = account?.slotsTotal
        if (slotsUsed != null && slotsTotal != null && slotsUsed >= slotsTotal) {
            return@withContext TorBoxWriteResult.Refused("SLOT_LIMIT")
        }
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            bodyPart(this)
            addFormDataPart("seed", "3")
        }.build()
        runCatching {
            val request = Request.Builder()
                .url(CREATE_TORRENT_URL)
                .header("Authorization", "Bearer $apiKey")
                .post(multipart)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                when {
                    !response.isSuccessful && response.code >= 500 -> {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Unknown
                    }
                    !response.isSuccessful -> {
                        val code = TorBoxResolve.errorCodeOf(text) ?: "HTTP ${response.code}"
                        if (code == "DUPLICATE_ITEM") TorBoxWriteResult.Refused("ALREADY_PRESENT")
                        else TorBoxWriteResult.Refused(code)
                    }
                    !parseEnvelopeSuccess(text) -> {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Unknown
                    }
                    else -> {
                        TorBoxCloudCache.invalidate()
                        TorBoxWriteResult.Ok
                    }
                }
            }
        }.getOrElse { error ->
            Log.w(TAG, "createtorrent failed: ${error.javaClass.simpleName}")
            TorBoxCloudCache.invalidate()
            TorBoxWriteResult.Unknown
        }
    }

    /** `download_state` words that mean the files are ready to stream. */
    private val COMPLETE_STATES = setOf("completed", "complete", "cached", "finished", "uploaded")

    /** `download_state` words that mean it is still working, whatever it says. */
    private val PENDING_STATES = setOf(
        "downloading", "uploading", "queued", "pending", "stalled", "metaDL".lowercase(),
        "checking", "paused", "error"
    )

}
