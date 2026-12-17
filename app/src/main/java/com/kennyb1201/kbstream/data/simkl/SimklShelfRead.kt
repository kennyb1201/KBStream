package com.kennyb1201.kbstream.data.simkl

import com.kennyb1201.kbstream.data.library.LibraryItem
import com.kennyb1201.kbstream.data.library.LibrarySource
import org.json.JSONArray
import org.json.JSONObject

/** The answer state of one Simkl hold/dropped shelf read. */
enum class SimklShelfReadStatus { OK, FAILED, PARKED }

/** One hold/dropped/custom-list read result. */
data class SimklShelfReadResult(
    val items: List<LibraryItem>,
    val answered: Boolean,
    val status: SimklShelfReadStatus
)

/**
 * Pure parsers and rules for Simkl's hold/dropped shelves and the beta custom
 * lists API (spec 2026-12-16, F2 + F3).
 *
 * Custom lists are beta and documented to change: every parser here ignores
 * unknown fields and turns a broken shape into an empty answer, never a crash.
 * A `premium_only` error on HTTP 200 is a GATE, not a list named "Upgrade".
 */
object SimklShelfReadRules {

    const val PREMIUM_ROW_TITLE = "Simkl lists — PRO/VIP"
    const val PREMIUM_EMPTY_COPY =
        "Custom lists need Simkl PRO or VIP. Your statuses and watchlist still work."
    const val HOLD_EMPTY_COPY = "Nothing on hold on Simkl."
    const val DROPPED_EMPTY_COPY = "Nothing dropped on Simkl."
    const val LIST_PAGE_LIMIT = 500
    const val PREMIUM_REMOTE_ID = "premium_only"

    /** The activity stamp section a hold/dropped/custom-list read gates on. */
    const val ACTIVITY_SECTION = "all"

    /** True when the body is Simkl's HTTP-200 premium-only gate. */
    fun isPremiumOnly(body: String?): Boolean {
        val raw = body?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return runCatching {
            val json = JSONObject(raw)
            val named = json.optString("error").equals("premium_only", ignoreCase = true) ||
                json.optString("error_code").equals("premium_only", ignoreCase = true) ||
                json.optString("code").equals("premium_only", ignoreCase = true) ||
                json.optString("error").contains("premium_only", ignoreCase = true)
            if (named) return@runCatching true
            // A beta gate body may nest the error; only read it as a gate when
            // it carries no list array, so a real list is never hidden.
            val hasLists = json.optJSONArray("lists") != null ||
                json.optJSONArray("items") != null ||
                json.optJSONArray("data") != null
            !hasLists && raw.contains("premium_only", ignoreCase = true)
        }.getOrDefault(false)
    }

    /** True for a non-2xx body that names the premium gate. */
    fun isPremiumOnlyError(code: Int, body: String?): Boolean =
        code == 403 && (
            body.orEmpty().contains("premium_only", ignoreCase = true) ||
                isPremiumOnly(body)
            )

    /**
     * Parses `GET /lists/user/{userId}`. Accepts a JSON array or an object with
     * `lists` (or `data`). Returns null for a shape break, so the caller can
     * fail soft without showing a placeholder list.
     */
    fun parseCustomLists(body: String?): List<SimklCustomList>? {
        val raw = body?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching {
            val root = org.json.JSONTokener(raw).nextValue()
            val array: JSONArray? = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("lists")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("items")
                else -> null
            } ?: return null
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() }
                        ?: obj.optLong("id", 0L).takeIf { it > 0L }?.toString()
                        ?: continue
                    val name = obj.optString("name").takeIf { it.isNotBlank() }
                        ?: obj.optString("title").takeIf { it.isNotBlank() }
                        ?: continue
                    val count = obj.optJSONObject("counts")?.optInt("items", -1)
                        ?.takeIf { it >= 0 }
                        ?: obj.optInt("item_count", -1).takeIf { it >= 0 }
                        ?: obj.optInt("items_count", -1).takeIf { it >= 0 }
                        ?: obj.optJSONArray("items")?.length()
                        ?: 0
                    add(
                        SimklCustomList(
                            id = id,
                            name = name,
                            itemCount = count,
                            url = obj.optString("url").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrNull()
    }

    /**
     * Parses one `GET /lists/{id}` page into Library rows.
     *
     * The beta payload has appeared as `{items:[...]}` and as a bare array,
     * and each item wraps a `movie` or `show` object. Any other shape answers
     * empty.
     */
    fun parseCustomListItems(
        body: String?,
        listId: String,
        listName: String
    ): List<LibraryItem>? {
        val raw = body?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching {
            val root = org.json.JSONTokener(raw).nextValue()
            val array: JSONArray? = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("items")
                    ?: root.optJSONArray("data")
                else -> null
            } ?: return null
            buildList {
                for (index in 0 until array.length()) {
                    val wrapper = array.optJSONObject(index) ?: continue
                    val media = wrapper.optJSONObject("movie")
                        ?: wrapper.optJSONObject("show")
                        ?: wrapper
                    val title = media.optString("title").takeIf { it.isNotBlank() }
                        ?: continue
                    val ids = media.optJSONObject("ids")
                    val rawType = wrapper.optString("type").ifBlank {
                        media.optString("type")
                    }.lowercase()
                    val isMovie = wrapper.has("movie") || rawType == "movie" ||
                        rawType == "movies" ||
                        (rawType.isBlank() && !wrapper.has("show"))
                    val simklId = (ids?.optInt("simkl_id", 0)?.takeIf { it > 0 }
                        ?: ids?.optInt("simkl", 0)?.takeIf { it > 0 })
                    val imdbId = ids?.optString("imdb")?.takeIf { it.startsWith("tt") }
                    val tmdbId = ids?.optString("tmdb")?.toIntOrNull()?.takeIf { it > 0 }
                        ?: ids?.optInt("tmdb", 0)?.takeIf { it > 0 }
                    if (simklId == null && imdbId == null && tmdbId == null) continue
                    val poster = media.optString("poster").takeIf { it.isNotBlank() }
                    add(
                        LibraryItem(
                            source = LibrarySource.SIMKL_LIST,
                            mediaType = if (isMovie) "movie" else "series",
                            title = title,
                            year = media.optInt("year", 0).takeIf { it > 0 },
                            posterUrl = poster?.let { path ->
                                if (path.startsWith("http")) path
                                else "https://simkl.in/posters/${path}_m.jpg"
                            },
                            imdbId = imdbId,
                            tmdbId = tmdbId,
                            simklId = simklId,
                            simklSlug = ids?.optString("slug")?.takeIf { it.isNotBlank() },
                            listName = listName,
                            listRemoteId = listId
                        )
                    )
                }
            }
        }.getOrNull()
    }
}

/** One Simkl custom list as the Library rail draws it. */
data class SimklCustomList(
    val id: String,
    val name: String,
    val itemCount: Int,
    val url: String? = null
)

/** True when this status is one of the read-only hold/dropped shelves. */
fun isSimklStatusShelf(status: String?): Boolean =
    status == SimklStatusRules.HOLD || status == SimklStatusRules.DROPPED

/**
 * A title in a fetched hold/dropped bucket must not contribute a Simkl CW or
 * Upcoming card (spec F2 discovery suppression).
 */
fun SimklShelfReadRules.isExcludedFromSimklRails(status: String?): Boolean {
    val normalized = status?.trim()?.lowercase()
    return normalized == SimklStatusRules.HOLD || normalized == SimklStatusRules.DROPPED
}
