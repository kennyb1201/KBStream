package com.kennyb1201.kbstream.data.simkl

import android.util.Log
import com.kennyb1201.kbstream.data.BackgroundWork
import com.kennyb1201.kbstream.data.addon.AppContextHolder
import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.sync.ProfileManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Simkl status writes, hold/dropped shelf reads and custom-list reads/writes
 * (spec 2026-12-16, F1 + F2 + F3).
 *
 * Status writes reuse the completion queue's durable, park/budget-aware drain.
 * Custom-list writes use the same queue and are serialized behind
 * [customListWriteMutex] (Simkl allows one POST/s and a per-list write lock).
 */

private const val STATUS_TAG = "SIMKL_STATUS"
private const val LISTS_TAG = "SIMKL_LISTS"

/** Serializes custom-list writes: Simkl allows one write at a time. */
private val customListWriteMutex = Mutex()

/** One status write. Suppression is already recorded by the caller. */
suspend fun SimklRepository.setSimklStatus(
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int? = null,
    title: String? = null,
    year: Int? = null,
    to: String,
    queueWhenParked: Boolean = true
): Boolean = sendSimklStatusImpl(
    mediaType = mediaType,
    imdbId = imdbId,
    tmdbId = tmdbId,
    simklId = simklId,
    title = title,
    year = year,
    to = to,
    queueWhenParked = queueWhenParked
)

/** The impl the queue replays; also the live status write. */
internal suspend fun SimklRepository.sendSimklStatusImpl(
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int?,
    title: String?,
    year: Int?,
    to: String,
    queueWhenParked: Boolean
): Boolean {
    val normalizedTo = to.trim().lowercase()
    if (!isConfigured() || !hasToken()) return false
    if (!SimklStatusRules.allowsStatus(mediaType, normalizedTo)) {
        // Movie hold is never sent, and completed goes through history.
        SimklStatusDiagnostics.record(normalizedTo, 0, false)
        return false
    }
    val ids = SimklAddToListIds(
        imdb = imdbId?.takeIf { it.isNotBlank() && it.startsWith("tt") },
        tmdb = tmdbId?.takeIf { it > 0 },
        simkl = simklId?.takeIf { it > 0 }
    )
    if (ids.imdb == null && ids.tmdb == null && ids.simkl == null) {
        SimklStatusDiagnostics.record(normalizedTo, 0, false)
        return false
    }

    val app = AppContextHolder.appContext
    fun queue(triggerDrain: Boolean = true): Boolean {
        if (!queueWhenParked || app == null) return false
        val entry = SimklCompletionEntry(
            kind = SimklCompletionKind.SET_STATUS.name,
            imdbId = imdbId.orEmpty(),
            tmdbId = tmdbId,
            title = title,
            to = normalizedTo,
            mediaType = mediaType,
            simklId = simklId,
            year = year,
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(app) ?: "",
            enqueuedAt = System.currentTimeMillis()
        )
        val queued = SimklCompletionQueue.enqueue(app, entry)
        if (queued && triggerDrain) SimklCompletionSubmission.requestDrain(app)
        val depth = if (app != null) SimklCompletionQueue.depth(app) else 0
        SimklStatusDiagnostics.record(normalizedTo, depth, false)
        return queued
    }

    if (!SimklDailyBudget.allows(SimklBudgetLeg.COMPLETIONS)) {
        Log.i(STATUS_TAG, "status $normalizedTo skipped: local Simkl budget spent")
        return queue()
    }
    val parkedMs = simklPlaybackParkMs()
    if (parkedMs > 0L) {
        Log.i(STATUS_TAG, "status $normalizedTo skipped: parked for ${parkedMs}ms")
        return queue()
    }
    if (app == null) {
        // A live send can still run without a context; no queue possible.
    }

    val isMovie = SimklStatusRules.isMovie(mediaType)
    val entry = SimklAddToListEntry(
        to = normalizedTo,
        title = title,
        year = year,
        ids = ids
    )
    val body = SimklAddToListRequest(
        movies = if (isMovie) listOf(entry) else emptyList(),
        shows = if (!isMovie) listOf(entry) else emptyList()
    )

    return try {
        SimklLegMeter.record(SimklLegMeter.COMPLETIONS)
        val response = api.addToWatchlist(trackedAuthHeader(), body)
        if (!response.isSuccessful) {
            val errorText = runCatching { response.errorBody()?.string() }.getOrNull()
            val rateLimited = noteSimklPlaybackRateLimit(
                response.code(),
                response.headers()["Retry-After"],
                errorFieldOf(errorText)
            )
            Log.e(
                STATUS_TAG,
                "status $normalizedTo failed code=${response.code()} " +
                    "rateLimited=$rateLimited"
            )
            val shouldQueue = rateLimited || response.code() >= 500
            val queuedNow = if (shouldQueue && queueWhenParked) queue() else false
            if (!queuedNow) {
                val depth = if (app != null) SimklCompletionQueue.depth(app) else 0
                SimklStatusDiagnostics.record(normalizedTo, depth, false)
            }
            return queuedNow
        }
        val parsed = response.body()
        val landed = SimklStatusRules.statusLanded(parsed, normalizedTo)
        if (!landed) {
            Log.w(STATUS_TAG, "status $normalizedTo did not land (not_found/downgrade)")
        }
        // A status move changes both the CW feed and the watchlist/shelf caches.
        runCatchingCancellable { invalidateStatusCaches() }
        val depth = if (app != null) SimklCompletionQueue.depth(app) else 0
        SimklStatusDiagnostics.record(normalizedTo, depth, landed)
        requestCompletionDrain(app)
        landed
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // Offline/airplane mode is not a refusal: queue the status write so it
        // lands on reconnect (spec acceptance 8), keeping the local suppression.
        Log.e(STATUS_TAG, "status $normalizedTo error: ${e.message}", e)
        val queuedNow = if (queueWhenParked) queue(triggerDrain = false) else false
        if (!queuedNow) {
            val depth = if (app != null) SimklCompletionQueue.depth(app) else 0
            SimklStatusDiagnostics.record(normalizedTo, depth, false)
        }
        queuedNow
    }
}

private fun requestCompletionDrain(app: android.content.Context?) {
    if (app == null) return
    if (SimklCompletionQueue.depth(app) > 0) {
        SimklCompletionSubmission.requestDrain(app)
    }
}

private suspend fun SimklRepository.invalidateStatusCaches() {
    clearStatusShelfCaches()
    // A status change can move a show between watching/hold/dropped, so the
    // all-shows and completed-tallies blobs must not answer with the old
    // status for the rest of their TTL.
    runCatchingCancellable { invalidateWatchedSnapshots() }
    runCatchingCancellable { invalidateShowLibraryCache() }
}

/*
 * ---------------------------------------------------------------------------
 * Hold/Dropped shelf reads (F2)
 * ---------------------------------------------------------------------------
 */

@Volatile
private var cachedStatusShelves: Map<String, List<LibraryItem>> = emptyMap()

@Volatile
private var cachedStatusShelvesOwner: Int? = null

@Volatile
private var cachedStatusShelvesAt: Map<String, Long> = emptyMap()

private const val STATUS_SHELF_TTL_MS = 15L * 60L * 1000L

/** Drops the shelf snapshot when the active Simkl account changed. */
private fun ensureStatusShelfOwner(authorization: String) {
    val owner = authorization.hashCode()
    if (cachedStatusShelvesOwner != owner) {
        cachedStatusShelvesOwner = owner
        cachedStatusShelves = emptyMap()
        cachedStatusShelvesAt = emptyMap()
    }
}

private fun allStatusShelfKeys(status: String): Set<String> =
    if (status == SimklStatusRules.HOLD) {
        setOf("shows", "anime")
    } else {
        setOf("shows", "anime", "movies")
    }

/** Clears the in-memory hold/dropped shelf snapshots. */
fun SimklRepository.clearStatusShelfCaches() {
    cachedStatusShelves = emptyMap()
    cachedStatusShelvesAt = emptyMap()
    cachedStatusShelvesOwner = null
}

/**
 * Reads one hold/dropped shelf. Two legs for hold (shows+anime), three for
 * dropped (shows+anime+movies). Fail-soft: a failed leg is not answered and
 * contributes nothing; the caller keeps the last good count.
 */
suspend fun SimklRepository.getSimklStatusShelf(
    status: String,
    forceRefresh: Boolean = false
): SimklShelfReadResult {
    val normalized = status.trim().lowercase()
    if (!isSimklStatusShelf(normalized)) {
        return SimklShelfReadResult(emptyList(), answered = false, status = SimklShelfReadStatus.FAILED)
    }
    if (!isConfigured() || !hasToken()) {
        return SimklShelfReadResult(emptyList(), answered = false, status = SimklShelfReadStatus.FAILED)
    }

    val auth = trackedAuthHeader()
    ensureStatusShelfOwner(auth)
    val key = normalized
    if (!forceRefresh) {
        val fetchedAt = cachedStatusShelvesAt[key] ?: 0L
        val fresh = System.currentTimeMillis() - fetchedAt < STATUS_SHELF_TTL_MS
        if (fresh) {
            cachedStatusShelves[key]?.let { cached ->
                return SimklShelfReadResult(cached, answered = true, status = SimklShelfReadStatus.OK)
            }
        }
    }

    if (readsAreParkedForStatus()) {
        val cached = cachedStatusShelves[key].orEmpty()
        return SimklShelfReadResult(
            cached,
            answered = cached.isNotEmpty(),
            status = SimklShelfReadStatus.PARKED
        )
    }
    if (!SimklDailyBudget.allows(SimklBudgetLeg.WATCHLIST)) {
        val cached = cachedStatusShelves[key].orEmpty()
        return SimklShelfReadResult(
            cached,
            answered = cached.isNotEmpty(),
            status = SimklShelfReadStatus.PARKED
        )
    }

    val legs = allStatusShelfKeys(normalized)
    var anyAnswered = false
    var anyFailed = false
    val out = mutableListOf<LibraryItem>()
    legs.forEach { leg ->
        val response = runCatchingCancellable {
            when (leg) {
                "shows" -> api.getStatusShowsRaw(auth, normalized)
                "anime" -> api.getStatusAnimeRaw(auth, normalized)
                else -> api.getStatusMoviesRaw(auth, normalized)
            }
        }.getOrNull()
        if (response == null || !response.isSuccessful) {
            anyFailed = true
            return@forEach
        }
        val raw = runCatching { response.body()?.string() }.getOrNull() ?: ""
        val parsed = parseStatusShelfBody(raw, leg)
        if (parsed != null) {
            anyAnswered = true
            parsed.forEach { row ->
                val typed = if (leg == "movies") row.copy(mediaType = "movie") else row
                out += typed.copy(source = LibrarySource.SIMKL_LIST)
            }
        } else {
            anyFailed = true
        }
    }

    val source = when (normalized) {
        SimklStatusRules.HOLD -> LibrarySource.SIMKL_ON_HOLD
        else -> LibrarySource.SIMKL_DROPPED
    }
    val rows = out.map { it.copy(source = source) }
    if (anyAnswered) {
        cachedStatusShelves = cachedStatusShelves + (key to rows)
        cachedStatusShelvesAt = cachedStatusShelvesAt + (key to System.currentTimeMillis())
        return SimklShelfReadResult(
            rows,
            answered = true,
            status = if (anyFailed) SimklShelfReadStatus.PARKED else SimklShelfReadStatus.OK
        )
    }
    val previous = cachedStatusShelves[key]
    return SimklShelfReadResult(
        previous.orEmpty(),
        answered = false,
        status = SimklShelfReadStatus.FAILED
    )
}

/** Strict shape gate for the verified GET /sync/all-items/anime/plantowatch. */
internal fun parseSimklAnimePlanToWatchBody(raw: String): List<LibraryItem>? {
    if (raw.isBlank()) return null
    val root = runCatching {
        org.json.JSONTokener(raw).nextValue() as? JSONObject
    }.getOrNull() ?: return null
    if (root.length() == 0) return emptyList()
    val anime = root.optJSONArray("anime") ?: return null
    if (anime.length() == 0) return emptyList()
    val parsed = parseStatusShelfBody(raw, "anime") ?: return null
    return parsed.map { it.copy(mediaType = "series") }
}

private fun parseStatusShelfBody(raw: String, leg: String): List<LibraryItem>? {
    if (raw.isBlank()) return null
    return runCatching {
        // Simkl all-items wraps in the type bucket; tolerate a bare array too.
        val array: JSONArray = when (val root = org.json.JSONTokener(raw).nextValue()) {
            is JSONArray -> root
            is JSONObject -> if (leg == "movies") {
                root.optJSONArray("movies")
            } else {
                root.optJSONArray("shows") ?: root.optJSONArray("anime")
            } ?: return null
            else -> return null
        }
        buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                if (leg == "movies") {
                    val movie = obj.optJSONObject("movie") ?: obj
                    val ids = movie.optJSONObject("ids") ?: continue
                    val title = movie.optString("title").takeIf { it.isNotBlank() }
                        ?: continue
                    val imdb = ids.optString("imdb").takeIf { it.startsWith("tt") }
                    val tmdb = ids.optString("tmdb").toIntOrNull()?.takeIf { it > 0 }
                        ?: ids.optInt("tmdb", 0).takeIf { it > 0 }
                    val simkl = ids.optInt("simkl", 0).takeIf { it > 0 }
                        ?: ids.optInt("simkl_id", 0).takeIf { it > 0 }
                    if (imdb == null && tmdb == null && simkl == null) continue
                    add(
                        LibraryItem(
                            source = LibrarySource.SIMKL_DROPPED,
                            mediaType = "movie",
                            title = title,
                            year = movie.optInt("year", 0).takeIf { it > 0 },
                            posterUrl = simklPosterUrl(movie.optString("poster")),
                            imdbId = imdb,
                            tmdbId = tmdb,
                            simklId = simkl,
                            simklSlug = ids.optString("slug").takeIf { it.isNotBlank() }
                        )
                    )
                } else {
                    val show = obj.optJSONObject("show") ?: obj.optJSONObject("anime") ?: continue
                    val ids = show.optJSONObject("ids") ?: continue
                    val title = show.optString("title").takeIf { it.isNotBlank() }
                        ?: continue
                    val imdb = ids.optString("imdb").takeIf { it.startsWith("tt") }
                    val tmdb = ids.optString("tmdb").toIntOrNull()?.takeIf { it > 0 }
                        ?: ids.optInt("tmdb", 0).takeIf { it > 0 }
                    val simkl = ids.optInt("simkl", 0).takeIf { it > 0 }
                        ?: ids.optInt("simkl_id", 0).takeIf { it > 0 }
                    if (imdb == null && tmdb == null && simkl == null) continue
                    add(
                        LibraryItem(
                            source = LibrarySource.SIMKL_DROPPED,
                            mediaType = "series",
                            title = title,
                            year = show.optInt("year", 0).takeIf { it > 0 },
                            posterUrl = simklPosterUrl(show.optString("poster")),
                            imdbId = imdb,
                            tmdbId = tmdb,
                            simklId = simkl,
                            simklSlug = ids.optString("slug").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }
    }.getOrNull()
}

private fun simklPosterUrl(raw: String?): String? {
    val path = raw?.trim().orEmpty()
    if (path.isEmpty()) return null
    return if (path.startsWith("http")) path else "https://simkl.in/posters/${path}_m.jpg"
}

/** Known status for Detail's ✓: reads the cached all-shows body and shelves. */
suspend fun SimklRepository.getKnownSimklStatus(
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int?
): String? {
    if (!isConfigured() || !hasToken()) return null
    val auth = runCatching { trackedAuthHeader() }.getOrNull()
    auth?.let { ensureStatusShelfOwner(it) }
    if (SimklStatusRules.isMovie(mediaType)) {
        val held = cachedStatusShelves[SimklStatusRules.HOLD].orEmpty()
        val dropped = cachedStatusShelves[SimklStatusRules.DROPPED].orEmpty()
        if (matchesStatusRow(held, imdbId, tmdbId, simklId)) return SimklStatusRules.HOLD
        if (matchesStatusRow(dropped, imdbId, tmdbId, simklId)) return SimklStatusRules.DROPPED
        return null
    }
    val token = runCatching { trackedAccessToken() }.getOrNull() ?: return null
    val body = runCatchingCancellable { getAllShowItemsCached(token) }.getOrNull()
    val match = if (imdbId.isNullOrBlank() && tmdbId == null) null else {
        body?.matchShow(imdbId.orEmpty(), tmdbId)
    }
    val simklMatch = if (match == null && simklId != null) {
        body?.shows?.firstOrNull { it.show?.ids?.simkl == simklId }
    } else null
    (match ?: simklMatch)?.status?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { return it }
    if (matchesStatusRow(cachedStatusShelves[SimklStatusRules.HOLD].orEmpty(), imdbId, tmdbId, simklId)) {
        return SimklStatusRules.HOLD
    }
    if (matchesStatusRow(cachedStatusShelves[SimklStatusRules.DROPPED].orEmpty(), imdbId, tmdbId, simklId)) {
        return SimklStatusRules.DROPPED
    }
    return null
}

private fun matchesStatusRow(
    rows: List<LibraryItem>,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int?
): Boolean = rows.any { row ->
    (imdbId != null && row.imdbId == imdbId) ||
        (tmdbId != null && row.tmdbId == tmdbId) ||
        (simklId != null && row.simklId == simklId)
}

private fun SimklRepository.readsAreParkedForStatus(): Boolean =
    runCatching { readsAreParked() }.getOrDefault(false)

/*
 * ---------------------------------------------------------------------------
 * Custom lists (F3, beta, PRO/VIP gate)
 * ---------------------------------------------------------------------------
 */

private const val PREMIUM_VERDICT_TTL_MS = 6L * 60L * 60L * 1000L
private const val CUSTOM_LISTS_TTL_MS = 15L * 60L * 1000L

@Volatile
private var cachedCustomLists: List<SimklCustomList>? = null
@Volatile
private var cachedCustomListsAt = 0L
@Volatile
private var cachedPremiumOnly: Boolean? = null
@Volatile
private var cachedPremiumOnlyAt = 0L
@Volatile
private var cachedCustomListItems: Map<String, List<LibraryItem>> = emptyMap()

@Volatile
private var cachedCustomListsOwner: Int? = null

/** Drops custom-list caches when the active Simkl account changed. */
private fun ensureCustomListsOwner(authorization: String) {
    val owner = authorization.hashCode()
    if (cachedCustomListsOwner != owner) {
        cachedCustomListsOwner = owner
        cachedCustomLists = null
        cachedCustomListsAt = 0L
        cachedPremiumOnly = null
        cachedPremiumOnlyAt = 0L
        cachedCustomListItems = emptyMap()
    }
}

fun SimklRepository.clearCustomListCaches() {
    cachedCustomLists = null
    cachedCustomListsAt = 0L
    cachedPremiumOnly = null
    cachedPremiumOnlyAt = 0L
    cachedCustomListItems = emptyMap()
    cachedCustomListsOwner = null
}

data class SimklCustomListsResult(
    val lists: List<SimklCustomList>,
    val premiumOnly: Boolean,
    val answered: Boolean
)

/** Reads the account's custom lists, caching the honest PRO/VIP verdict. */
suspend fun SimklRepository.getSimklCustomLists(
    userId: String,
    forceRefresh: Boolean = false
): SimklCustomListsResult {
    if (!isConfigured() || !hasToken()) {
        return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)
    }
    val auth = trackedAuthHeader()
    ensureCustomListsOwner(auth)
    val now = System.currentTimeMillis()
    if (!forceRefresh) {
        val premium = cachedPremiumOnly
        if (premium != null && now - cachedPremiumOnlyAt < PREMIUM_VERDICT_TTL_MS) {
            if (premium) {
                return SimklCustomListsResult(emptyList(), premiumOnly = true, answered = true)
            }
            val lists = cachedCustomLists
            if (lists != null && now - cachedCustomListsAt < CUSTOM_LISTS_TTL_MS) {
                return SimklCustomListsResult(lists, premiumOnly = false, answered = true)
            }
        }
    }
    if (readsAreParkedForStatus() ||
        !SimklDailyBudget.allows(SimklBudgetLeg.WATCHLIST)
    ) {
        return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)
    }
    if (userId.isBlank()) {
        return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)
    }

    val response = runCatchingCancellable {
        api.getCustomListsRaw(auth, userId)
    }.getOrNull() ?: return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)

    val body = runCatching { response.body()?.string() }.getOrNull()
    if (!response.isSuccessful) {
        val err = runCatching { response.errorBody()?.string() }.getOrNull()
        if (SimklShelfReadRules.isPremiumOnlyError(response.code(), err)) {
            cachedPremiumOnly = true
            cachedPremiumOnlyAt = now
            cachedCustomLists = emptyList()
            SimklListsDiagnostics.record(0, premium = true)
            return SimklCustomListsResult(emptyList(), premiumOnly = true, answered = true)
        }
        return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)
    }
    if (SimklShelfReadRules.isPremiumOnly(body)) {
        // HTTP 200 carrying premium_only: a gate, never a placeholder list.
        cachedPremiumOnly = true
        cachedPremiumOnlyAt = now
        cachedCustomLists = emptyList()
        SimklListsDiagnostics.record(0, premium = true)
        return SimklCustomListsResult(emptyList(), premiumOnly = true, answered = true)
    }
    val parsed = SimklShelfReadRules.parseCustomLists(body)
    if (parsed == null) {
        // Shape break: fail soft empty, never a crash or a fake list.
        return SimklCustomListsResult(emptyList(), premiumOnly = false, answered = false)
    }
    cachedPremiumOnly = false
    cachedPremiumOnlyAt = now
    cachedCustomLists = parsed
    cachedCustomListsAt = now
    SimklListsDiagnostics.record(parsed.size, premium = false)
    return SimklCustomListsResult(parsed, premiumOnly = false, answered = true)
}

/** Reads one custom list, all pages (limit 500), defensively. */
suspend fun SimklRepository.getSimklCustomListItems(
    listId: String,
    listName: String
): List<LibraryItem>? {
    if (!isConfigured() || !hasToken() || listId.isBlank()) return null
    val auth = trackedAuthHeader()
    ensureCustomListsOwner(auth)
    if (readsAreParkedForStatus()) {
        return cachedCustomListItems[listId]
    }
    val out = mutableListOf<LibraryItem>()
    var page = 1
    val maxPages = 20
    while (page <= maxPages) {
        if (!SimklDailyBudget.allows(SimklBudgetLeg.WATCHLIST)) {
            return if (page == 1) null else out
        }
        val response = runCatchingCancellable {
            api.getCustomListItemsRaw(
                authorization = auth,
                id = listId,
                page = page,
                limit = SimklShelfReadRules.LIST_PAGE_LIMIT
            )
        }.getOrNull() ?: return if (out.isEmpty()) cachedCustomListItems[listId] else out
        if (!response.isSuccessful) {
            val err = runCatching { response.errorBody()?.string() }.getOrNull()
            if (SimklShelfReadRules.isPremiumOnlyError(response.code(), err)) {
                cachedPremiumOnly = true
                cachedPremiumOnlyAt = System.currentTimeMillis()
                return null
            }
            return if (out.isEmpty()) cachedCustomListItems[listId] else out
        }
        val raw = runCatching { response.body()?.string() }.getOrNull()
        if (SimklShelfReadRules.isPremiumOnly(raw)) {
            cachedPremiumOnly = true
            cachedPremiumOnlyAt = System.currentTimeMillis()
            return null
        }
        val parsed = SimklShelfReadRules.parseCustomListItems(raw, listId, listName)
            ?: return if (out.isEmpty()) null else out
        out += parsed
        val totalPages = runCatching {
            val root = JSONObject(raw.orEmpty())
            val pagination = root.optJSONObject("pagination")
            val explicit = pagination?.optInt("total_pages", -1)
                ?.takeIf { it > 0 }
                ?: pagination?.optInt("pages", -1)?.takeIf { it > 0 }
            explicit ?: run {
                val total = pagination?.optInt("total", -1)?.takeIf { it > 0 }
                    ?: root.optInt("total", -1).takeIf { it > 0 }
                if (total != null) {
                    ((total + SimklShelfReadRules.LIST_PAGE_LIMIT - 1) /
                        SimklShelfReadRules.LIST_PAGE_LIMIT).coerceAtLeast(1)
                } else if (parsed.size >= SimklShelfReadRules.LIST_PAGE_LIMIT) {
                    page + 1
                } else {
                    1
                }
            }
        }.getOrDefault(1)
        if (page >= totalPages || parsed.isEmpty()) break
        page += 1
    }
    cachedCustomListItems = cachedCustomListItems + (listId to out)
    SimklListsDiagnostics.record(
        count = cachedCustomLists?.size ?: 0,
        premium = cachedPremiumOnly == true,
        items = out.size
    )
    return out
}

suspend fun SimklRepository.mutateCustomList(
    listId: String,
    add: Boolean,
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int? = null,
    title: String? = null,
    year: Int? = null,
    queueWhenParked: Boolean = true
): Boolean = mutateCustomListImpl(
    listId = listId,
    add = add,
    mediaType = mediaType,
    imdbId = imdbId,
    tmdbId = tmdbId,
    simklId = simklId,
    title = title,
    year = year,
    queueWhenParked = queueWhenParked
)

internal suspend fun SimklRepository.mutateCustomListImpl(
    listId: String,
    add: Boolean,
    mediaType: String,
    imdbId: String?,
    tmdbId: Int?,
    simklId: Int?,
    title: String?,
    year: Int?,
    queueWhenParked: Boolean
): Boolean {
    if (!isConfigured() || !hasToken() || listId.isBlank()) return false
    val ids = SimklAddToListIds(
        imdb = imdbId?.takeIf { it.isNotBlank() && it.startsWith("tt") },
        tmdb = tmdbId?.takeIf { it > 0 },
        simkl = simklId?.takeIf { it > 0 }
    )
    if (ids.imdb == null && ids.tmdb == null && ids.simkl == null) return false
    val app = AppContextHolder.appContext

    fun queue(triggerDrain: Boolean = true): Boolean {
        if (!queueWhenParked || app == null) return false
        val entry = SimklCompletionEntry(
            kind = if (add) SimklCompletionKind.SIMKL_LIST_ADD.name
            else SimklCompletionKind.SIMKL_LIST_REMOVE.name,
            imdbId = imdbId.orEmpty(),
            tmdbId = tmdbId,
            title = title,
            mediaType = mediaType,
            simklId = simklId,
            listId = listId,
            year = year,
            profileId = com.kennyb1201.kbstream.data.sync.ProfileStorage
                .effectiveProfileId(app) ?: "",
            enqueuedAt = System.currentTimeMillis()
        )
        val queued = SimklCompletionQueue.enqueue(app, entry)
        if (queued && triggerDrain) SimklCompletionSubmission.requestDrain(app)
        return queued
    }

    if (!SimklDailyBudget.allows(SimklBudgetLeg.COMPLETIONS)) return queue()
    val parkedMs = simklPlaybackParkMs()
    if (parkedMs > 0L) return queue()

    val isMovie = SimklStatusRules.isMovie(mediaType)
    val write = SimklListWriteEntry(
        title = title,
        year = year,
        ids = ids
    )
    val body = SimklListItemsRequest(
        movies = if (isMovie) listOf(write) else emptyList(),
        shows = if (!isMovie) listOf(write) else emptyList()
    )

    return customListWriteMutex.withLock {
        try {
            SimklLegMeter.record(SimklLegMeter.COMPLETIONS)
            val response = if (add) {
                api.addCustomListItems(trackedAuthHeader(), listId, body)
            } else {
                api.removeCustomListItems(trackedAuthHeader(), listId, body)
            }
            if (!response.isSuccessful) {
                val errText = runCatching { response.errorBody()?.string() }.getOrNull()
                val rateLimited = noteSimklPlaybackRateLimit(
                    response.code(),
                    response.headers()["Retry-After"],
                    errorFieldOf(errText)
                )
                if ((rateLimited || response.code() >= 500) && queueWhenParked) {
                    return@withLock queue()
                }
                Log.w(
                    LISTS_TAG,
                    "list ${if (add) "add" else "remove"} failed code=${response.code()} " +
                        "premium=${SimklShelfReadRules.isPremiumOnlyError(response.code(), errText)} " +
                        "rateLimited=$rateLimited"
                )
                return@withLock false
            }
            // Parse defensively: not_found/wrong_type mean the title did not land.
            val raw = runCatching { response.body()?.string() }.getOrNull()
            val landed = customListWriteLanded(raw)
            if (landed) {
                cachedCustomListItems = cachedCustomListItems - listId
                cachedCustomLists = cachedCustomLists?.map { list ->
                    if (list.id == listId) {
                        list.copy(
                            itemCount = (list.itemCount + if (add) 1 else -1).coerceAtLeast(0)
                        )
                    } else {
                        list
                    }
                }
                SimklListsDiagnostics.record(
                    count = cachedCustomLists?.size ?: 0,
                    premium = cachedPremiumOnly == true,
                    items = 0
                )
            }
            landed
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LISTS_TAG, "list write error: ${e.message}", e)
            if (queueWhenParked) queue(triggerDrain = false) else false
        }
    }
}

private fun customListWriteLanded(raw: String?): Boolean {
    val body = raw?.trim().orEmpty()
    if (body.isEmpty()) return true
    return runCatching {
        val json = JSONObject(body)
        val notFound = json.optJSONArray("not_found")
        val wrongType = json.optJSONArray("wrong_type")
        val nf = notFound != null && notFound.length() > 0
        val wt = wrongType != null && wrongType.length() > 0
        val added = json.optInt("added", -1)
        val existing = json.optInt("existing", -1)
        if (nf || wt) return@runCatching false
        if (added >= 0 || existing >= 0) return@runCatching added > 0 || existing > 0
        true
    }.getOrDefault(true)
}

/** Used by LibraryViewModel to resolve the account's numeric user id once. */
suspend fun SimklRepository.customListsUserId(): String? {
    if (!isConfigured() || !hasToken()) return null
    val user = runCatchingCancellable { getAccountInfoImpl() }.getOrNull() ?: return null
    return (user.userId ?: user.id)?.toString()?.takeIf { it.isNotBlank() }
}

/** Background helper for callers that cannot suspend. */
internal fun SimklRepository.requestStatusShelfWarm() {
    val app = AppContextHolder.appContext ?: return
    BackgroundWork.launch {
        runCatchingCancellable { getSimklStatusShelf(SimklStatusRules.HOLD) }
        runCatchingCancellable { getSimklStatusShelf(SimklStatusRules.DROPPED) }
    }
}
