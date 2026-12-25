package com.kennyb1201.kbstream.data.anime

import android.content.Context
import com.kennyb1201.kbstream.data.kitsu.KitsuAuth
import com.kennyb1201.kbstream.data.kitsu.KitsuTokenStore
import org.json.JSONObject

/**
 * The read-only AniList and Kitsu tracker legs (spec 2026-11-13, F2).
 *
 * Both services hold a public profile's anime list: an entry per anime, with the
 * viewer's status and how many episodes they have watched. That is the same
 * information the Simkl and Trakt legs read from their accounts, so these legs
 * feed Continue Watching and Upcoming the same way - a leg, never a gate, and
 * dormant when no username is entered.
 *
 * v1 is READ-ONLY and account-free in the credential sense: a username, a public
 * list, no token. A private profile reads nothing, and the Settings row says so
 * rather than presenting the silence as an empty list.
 *
 * The entries are keyed by the SERVICE's id - which is what the caller uses to
 * recognise the same title across legs - and the TMDB bridge is a title match
 * (see [animeTmdbTitleMatch]): neither service has a TMDB id, so the title is the
 * only identity both ends share, and it is accepted only on an exact normalized
 * match.
 */
internal object AnimeTrackerLegs {

    /**
     * AniList's answer for [username]'s anime list. When [context] is connected
     * and the username is the connected account, the own-list read is
     * authenticated so a private list reads too; failure falls back to public.
     */
    suspend fun readAniList(username: String?, context: Context? = null): AnimeTrackerRead {
        val name = username?.trim().orEmpty()
        if (name.isEmpty()) return AnimeTrackerRead.NotConfigured

        val collection =
            runCatching {
                if (context != null) {
                    val stored = AniListTokenStore(context).read()
                    val connectedName = stored?.viewerName ?: AniListAuth.viewerName(context)
                    if (connectedName != null && connectedName.equals(name, ignoreCase = true)) {
                        val token = AniListAuth.accessToken(context)
                        if (token != null) {
                            val authed = AniListClient.mediaListCollectionAuthed(
                                token,
                                stored?.viewerId
                            )
                            if (authed != null) return@runCatching authed
                        }
                    }
                }
                AniListClient.mediaListCollection(name)
            }.getOrElse { error ->
                return AnimeTrackerRead.Failed(error)
            } ?: return AnimeTrackerRead.Unreadable("AniList returned no list for '$name'")

        val lists = collection.optJSONArray("lists")
            ?: return AnimeTrackerRead.Unreadable("AniList returned no lists for '$name'")

        val entries = ArrayList<AnimeTrackerEntry>()
        for (index in 0 until lists.length()) {
            val list = lists.optJSONObject(index) ?: continue
            val listStatus = list.optString("status")
            val rows = list.optJSONArray("entries") ?: continue

            for (rowIndex in 0 until rows.length()) {
                parseAniListEntry(rows.optJSONObject(rowIndex), listStatus)?.let { entries += it }
            }
        }

        return AnimeTrackerRead.Ok(entries)
    }

    /**
     * Kitsu's answer for [username]'s public anime library, one [slice] of it.
     *
     * Rewritten for spec 2026-11-29 (audit G14). The read used to walk two pages
     * of 20 UNFILTERED rows and hand them on, so a caller filtering for
     * COMPLETED (Upcoming/Calendar) or CURRENT (Continue Watching) saw only what
     * survived that 40-row cut: a library over 40 entries lost anime that an
     * AniList-only or Simkl-only viewer kept. Now the status filter rides the
     * request (`KitsuClient.libraryEntries(status=...)`), so the budget bounds the
     * slice the caller actually uses instead of the mixed feed.
     *
     * [maxPages] is a real budget, not a silent cut: the answer says whether it is
     * [AnimeTrackerRead.Ok.complete], and a truncated read is the fast paint that
     * a completion pass (see [KitsuSliceRules.COMPLETE_MAX_PAGES]) follows. The
     * fast budget still exists because Kitsu is read at one request a second and
     * a bigger crawl must not sit on the Home-load critical path.
     *
     * A COMPLETION read's complete answer is remembered briefly (per username and
     * slice), so the republish that follows it - and a second caller arriving
     * moments later - does not crawl the same slice again. Fast reads are never
     * remembered: Continue Watching is exactly where a stale progress count would
     * be seen, and those reads are cheap by design.
     *
     * A filtered read that comes back with a row of another status is a FAILED
     * read: the server ignored the filter, and serving that would be serving a
     * truncated answer as a complete one.
     */
    suspend fun readKitsu(
        username: String?,
        slice: KitsuSlice = KitsuSlice.ALL,
        maxPages: Int = KitsuSliceRules.FAST_MAX_PAGES,
        context: Context? = null
    ): AnimeTrackerRead {
        val name = username?.trim().orEmpty()
        if (name.isEmpty()) return AnimeTrackerRead.NotConfigured

        cachedKitsuSlice(name, slice)?.let { cached ->
            return AnimeTrackerRead.Ok(cached, complete = true)
        }

        var authedToken: String? = null
        var authedUserId: String? = null
        if (context != null) {
            val connectedName = KitsuTokenStore(context).read()?.viewerName
                ?: KitsuAuth.viewerName(context)
            if (connectedName != null && connectedName.equals(name, ignoreCase = true)) {
                authedToken = KitsuAuth.accessToken(context)
                if (authedToken != null) {
                    authedUserId = runCatching { KitsuAuth.viewerId(context) }.getOrNull()
                }
            }
        }

        val userId = authedUserId ?: runCatching { KitsuClient.userIdByName(name) }
            .getOrElse { error -> return AnimeTrackerRead.Failed(error) }
            ?: return AnimeTrackerRead.Unreadable("Kitsu has no user named '$name'")

        val entries = ArrayList<AnimeTrackerEntry>()
        var complete = false
        var page = 0

        while (page < maxPages.coerceAtLeast(1)) {
            val offset = KitsuSliceRules.pageOffset(page, KitsuClient.PAGE_LIMIT)
                            val body =
                    runCatching {
                        var pageBody = KitsuClient.libraryEntries(
                            userId,
                            offset = offset,
                            status = slice.wire,
                            accessToken = authedToken
                        )
                        if (pageBody == null && authedToken != null) {
                            pageBody = KitsuClient.libraryEntries(
                                userId,
                                offset = offset,
                                status = slice.wire,
                                accessToken = null
                            )
                        }
                        pageBody
                    }.getOrElse { error -> return AnimeTrackerRead.Failed(error) }
                        ?: return AnimeTrackerRead.Unreadable("Kitsu library read failed for '$name'")

            val included = includedAnimeById(body)
            val data = body.optJSONArray("data")
            val rows = data?.length() ?: 0

            for (index in 0 until rows) {
                val entry = parseKitsuEntry(data?.optJSONObject(index), included) ?: continue
                val expected = slice.expectedStatus
                if (expected != null && entry.status != expected) {
                    return AnimeTrackerRead.Failed(
                        IllegalStateException(
                            "Kitsu ignored filter[status]=${slice.wire} for '$name'"
                        )
                    )
                }
                entries += entry
            }

            complete =
                KitsuSliceRules.isComplete(
                    rowsOnPage = rows,
                    pageLimit = KitsuClient.PAGE_LIMIT,
                    offset = offset,
                    total = filteredTotal(body)
                )
            if (complete) break
            page += 1
        }

        // Only the COMPLETION pass's answer is held: it is the expensive one, and
        // the republish it triggers lands well inside the window. A fast read is
        // two spaced requests and must always be fresh.
        if (complete && maxPages > KitsuSliceRules.FAST_MAX_PAGES) {
            rememberKitsuSlice(name, slice, entries)
        }
        return AnimeTrackerRead.Ok(entries, complete = complete)
    }

    /** Kitsu's `meta.count` for the request (the FILTERED total), or null. */
    private fun filteredTotal(body: JSONObject): Int? =
        body.optJSONObject("meta")
            ?.optInt("count", -1)
            ?.takeIf { it >= 0 }

    /**
     * A completion pass's slice, per username and slice, held for a minute
     * (G14 F3): long enough for the republish, short enough that a completed
     * episode shows up on the next Home refresh.
     */
    private data class KitsuSliceCacheEntry(
        val entries: List<AnimeTrackerEntry>,
        val atMs: Long
    )

    private const val KITSU_SLICE_TTL_MS = 60_000L

    private val kitsuSlices = HashMap<String, KitsuSliceCacheEntry>()

    /** The completion passes already claimed, per slice, for the retry guard. */
    private val kitsuCompletionAttempts = HashMap<String, Long>()

    private fun kitsuSliceKey(name: String, slice: KitsuSlice): String =
        "$name|${slice.name}"

    @Synchronized
    private fun cachedKitsuSlice(name: String, slice: KitsuSlice): List<AnimeTrackerEntry>? {
        val key = kitsuSliceKey(name, slice)
        val cached = kitsuSlices[key] ?: return null
        if (System.currentTimeMillis() - cached.atMs > KITSU_SLICE_TTL_MS) {
            kitsuSlices.remove(key)
            return null
        }
        return cached.entries
    }

    @Synchronized
    private fun rememberKitsuSlice(
        name: String,
        slice: KitsuSlice,
        entries: List<AnimeTrackerEntry>
    ) {
        kitsuSlices[kitsuSliceKey(name, slice)] = KitsuSliceCacheEntry(
            entries = entries.toList(),
            atMs = System.currentTimeMillis()
        )
    }

    /**
     * Claims the one completion pass for ([username], [slice]) per cooldown
     * window (G14 F3), or answers false when one is not due.
     *
     * The caller runs the pass only when this returns true: every Home refresh
     * re-reads a truncated slice, and an unclaimed pass would retry a crawl that
     * is several one-second-spaced requests, on every refresh.
     */
    @Synchronized
    fun claimKitsuCompletion(username: String?, slice: KitsuSlice): Boolean {
        val name = username?.trim().orEmpty()
        if (name.isEmpty()) return false
        val key = kitsuSliceKey(name, slice)
        val now = System.currentTimeMillis()
        if (
            !KitsuSliceRules.shouldRequestCompletion(
                complete = false,
                lastAttemptAtMs = kitsuCompletionAttempts[key],
                nowMs = now
            )
        ) {
            return false
        }
        kitsuCompletionAttempts[key] = now
        return true
    }

    /** Test hook: forgets the slice cache and the completion guard. */
    @Synchronized
    internal fun resetKitsuSlicesForTest() {
        kitsuSlices.clear()
        kitsuCompletionAttempts.clear()
    }

    internal fun parseAniListEntry(row: JSONObject?, listStatus: String): AnimeTrackerEntry? {
        val entry = row ?: return null
        val media = entry.optJSONObject("media") ?: return null
        val titles = media.optJSONObject("title")

        val names =
            listOfNotNull(
                titles?.optString("english"),
                titles?.optString("romaji")
            ).filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return null

        return AnimeTrackerEntry(
            titles = names,
            progress = entry.optInt("progress", 0).coerceAtLeast(0),
            episodes = media.optInt("episodes", 0).takeIf { it > 0 },
            status = aniListStatus(entry.optString("status").ifBlank { listStatus }),
            nextAiringAtSeconds =
                media.optJSONObject("nextAiringEpisode")
                    ?.optLong("airingAt", 0L)
                    ?.takeIf { it > 0L },
            nextAiringEpisode =
                media.optJSONObject("nextAiringEpisode")
                    ?.optInt("episode", 0)
                    ?.takeIf { it > 0 }
        )
    }

    internal fun parseKitsuEntry(
        row: JSONObject?,
        included: Map<String, JSONObject>
    ): AnimeTrackerEntry? {
        val entry = row ?: return null
        val attributes = entry.optJSONObject("attributes") ?: return null

        val animeId =
            entry.optJSONObject("relationships")
                ?.optJSONObject("anime")
                ?.optJSONObject("data")
                ?.optString("id")
                ?.takeIf { it.isNotBlank() } ?: return null

        val anime = included[animeId] ?: return null
        val animeAttributes = anime.optJSONObject("attributes") ?: return null
        val titles = animeAttributes.optJSONObject("titles")

        val names =
            listOfNotNull(
                animeAttributes.optString("canonicalTitle"),
                titles?.optString("en"),
                titles?.optString("en_jp")
            ).filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return null

        return AnimeTrackerEntry(
            titles = names,
            progress = attributes.optInt("progress", 0).coerceAtLeast(0),
            episodes = animeAttributes.optInt("episodeCount", 0).takeIf { it > 0 },
            status = kitsuStatus(attributes.optString("status")),
            nextAiringAtSeconds = null
        )
    }

    /** Kitsu's `included` array, keyed by resource id (`anime` resources only). */
    internal fun includedAnimeById(body: JSONObject): Map<String, JSONObject> {
        val included = body.optJSONArray("included") ?: return emptyMap()
        val out = HashMap<String, JSONObject>(included.length())
        for (index in 0 until included.length()) {
            val resource = included.optJSONObject(index) ?: continue
            if (resource.optString("type") != "anime") continue
            val id = resource.optString("id").takeIf { it.isNotBlank() } ?: continue
            out[id] = resource
        }
        return out
    }
}
