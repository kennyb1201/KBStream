package com.kennyb1201.kbstream.data.tvdb

import android.content.Context
import android.util.Log
import com.kennyb1201.kbstream.data.reporting.TvdbTrace
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads and caches the extended TVDB records used by F7-F21 (spec 2026-12-14)
 * and exposes the gap-fill answers to the Detail screens, Search and lists.
 *
 * Lazy and bounded: a record is fetched only when a Detail open (or a list
 * import) asks for it, cached with the order catalogue TTLs, and a failure
 * answers null so the existing sources keep the screen exactly as it was.
 * Profile-scoped like every TVDB cache; never logs a credential.
 */
internal object TvdbExtrasRepository {

    private const val TAG = "TvdbExtras"
    private const val ALIAS_PREFS = "kbstream_tvdb_aliases"
    private const val KEY_ALIAS_INDEX = "alias_index"

    private data class TvdbAliasEntry(
        val tmdbId: Int,
        val tvdbId: Int,
        val mediaType: String,
        val canonicalName: String,
        val aliases: List<String>
    )

    private val aliasMemory = ConcurrentHashMap<String, MutableList<TvdbAliasEntry>>()

    private fun aliasPrefs(context: Context) =
        Prefs.file(
            context.applicationContext,
            ProfileStorage.prefsName(context.applicationContext, ALIAS_PREFS)
        )

    private fun aliasMemKey(context: Context): String =
        ProfileStorage.activeProfileId(context) ?: "global"

    private fun parseRaw(
        raw: String?,
        mediaType: String,
        tvdbId: Int
    ): TvdbSeriesExtras? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching {
            parseTvdbSeriesExtras(JSONObject(text), mediaType, tvdbId)
        }.getOrNull()
    }

    /** The series' extended record (F7-F16), cached; null on any failure. */
    suspend fun seriesExtras(
        context: Context,
        tvdbId: Int?,
        tmdbId: Int? = null,
        background: Boolean = false
    ): TvdbSeriesExtras? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        val key = "series_$id"
        TvdbExtrasStore.get(context, key)?.let { raw ->
            return parseRaw(raw, "series", id)?.also { indexAliases(context, it, tmdbId) }
        }
        val data = runCatching {
            TvdbApiClient.seriesExtrasRaw(context, id, background)
        }.getOrNull() ?: return null
        val raw = data.toString()
        TvdbExtrasStore.put(context, key, raw)
        return parseRaw(raw, "series", id)?.also { indexAliases(context, it, tmdbId) }
    }

    /** The movie's extended record (F17), cached; null on any failure. */
    suspend fun movieExtras(
        context: Context,
        tvdbId: Int?,
        tmdbId: Int? = null,
        background: Boolean = false
    ): TvdbSeriesExtras? {
        val id = tvdbId?.takeIf { it > 0 } ?: return null
        val key = "movie_$id"
        TvdbExtrasStore.get(context, key)?.let { raw ->
            return parseRaw(raw, "movie", id)
        }
        val data = runCatching {
            TvdbApiClient.movieExtrasRaw(context, id, background)
        }.getOrNull() ?: return null
        val raw = data.toString()
        TvdbExtrasStore.put(context, key, raw)
        return parseRaw(raw, "movie", id)
    }

    /** One episode's extended record (F9/F11/F19), cached; null on failure. */
    suspend fun episodeExtras(
        context: Context,
        episodeId: Int?,
        background: Boolean = false
    ): TvdbEpisodeExtras? {
        val id = episodeId?.takeIf { it > 0 } ?: return null
        val key = "episode_$id"
        TvdbExtrasStore.get(context, key)?.let { raw ->
            return runCatching {
                parseTvdbEpisodeExtras(JSONObject(raw))
            }.getOrNull()
        }
        val data = runCatching {
            TvdbApiClient.episodeExtrasRaw(context, id, background)
        }.getOrNull() ?: return null
        val raw = data.toString()
        TvdbExtrasStore.put(context, key, raw)
        return runCatching { parseTvdbEpisodeExtras(JSONObject(raw)) }.getOrNull()
    }

    /** One curated TVDB list (F18); null on failure. */
    suspend fun tvdbList(
        context: Context,
        listId: Int?,
        background: Boolean = false
    ): TvdbListData? {
        val id = listId?.takeIf { it > 0 } ?: return null
        val key = "list_$id"
        TvdbExtrasStore.get(context, key)?.let { raw ->
            return runCatching { parseTvdbList(JSONObject(raw)) }.getOrNull()
        }
        val data = runCatching {
            TvdbApiClient.listRaw(context, id, background)
        }.getOrNull() ?: return null
        val raw = data.toString()
        TvdbExtrasStore.put(context, key, raw)
        return runCatching { parseTvdbList(JSONObject(raw)) }.getOrNull()
    }

    /**
     * F18: a TVDB list resolved to TMDB ids, in list order. Rows that cannot be
     * resolved are dropped (never a crash, never a dead rail); the rest carry
     * the add-on key style `tvdb:<id>` and the TMDB id.
     */
    suspend fun listRows(
        context: Context,
        listId: Int?,
        background: Boolean = false
    ): List<TvdbListResolvedRow> {
        val list = tvdbList(context, listId, background) ?: return emptyList()
        val out = ArrayList<TvdbListResolvedRow>(list.entries.size)
        list.entries.forEach { entry ->
            val tmdbId = runCatching {
                TvdbIdResolver.resolveTvdbIdToTmdb(
                    context,
                    entry.tvdbId.toString(),
                    entry.mediaType
                )
            }.getOrNull() ?: return@forEach
            out += TvdbListResolvedRow(
                tvdbId = entry.tvdbId,
                mediaType = entry.mediaType,
                tmdbId = tmdbId,
                name = entry.name
            )
        }
        return out
    }

    /**
     * The extended record for a Detail title: series resolves its TVDB id from
     * the existing TMDB external-id bridge; a movie resolves its TVDB id the
     * same way (F17). Null for anything that cannot be resolved.
     */
    suspend fun extrasForDetail(
        context: Context,
        mediaType: String,
        tmdbId: Int,
        background: Boolean = false
    ): TvdbSeriesExtras? {
        val type = if (mediaType == "movie") "movie" else "series"
        val tvdbId = runCatching {
            TmdbRepository.getInstance(context).resolveTvdbId(tmdbId, type)
        }.getOrNull()?.takeIf { it > 0 } ?: return null
        return if (type == "movie") {
            movieExtras(context, tvdbId, tmdbId, background)
        } else {
            seriesExtras(context, tvdbId, tmdbId, background)
        }
    }

    /**
     * F7: the TVDB content rating for the kids gate. Resolves the TVDB id and
     * the extended record, records a diagnostics line naming the source and
     * never a credential. Null when TVDB has no usable rating.
     */
    suspend fun kidsRating(
        context: Context,
        mediaType: String,
        tmdbId: Int
    ): TvdbRatingFill? {
        val extras = extrasForDetail(context, mediaType, tmdbId) ?: return null
        val fill = tvdbStrictestRating(null, extras.contentRatings) ?: return null
        val line = tvdbRatingTraceLine(extras.tvdbId, fill.rating, fill.source)
        Log.i(TAG, line)
        TvdbTrace.note(line)
        return fill
    }

    /**
     * F11: episode credits gap-fill (names only). Fetches the episode extended
     * record only when the caller has an episode id and thin TMDB credits.
     */
    suspend fun episodeCreditsFor(
        context: Context,
        episodeId: Int?,
        tmdbCastNames: List<String>,
        tmdbDirectors: List<String>,
        background: Boolean = false
    ): TvdbEpisodeCreditsFill? {
        val extras = episodeExtras(context, episodeId, background = background) ?: return null
        return tvdbEpisodeCreditsFill(
            tmdbCastNames = tmdbCastNames,
            tmdbDirectors = tmdbDirectors,
            characters = extras.characters,
            crewNames = extras.directors
        )
    }

    /**
     * F19: the TVDB person image for [personName] only where the existing
     * TMDB actor image is missing. Existing actor flow only; no person page.
     */
    fun personImageFill(
        tmdbImage: String?,
        characters: List<TvdbCharacterCredit>,
        personName: String
    ): String? {
        return tvdbPersonImageFill(tmdbImage, tvdbPersonImageFor(personName, characters))
    }

    /** F10: the cached TVDB season poster URL for one season, if any. */
    suspend fun seasonPoster(
        context: Context,
        tvdbId: Int?,
        season: Int,
        background: Boolean = false
    ): String? {
        if (season < 0) return null
        return seriesExtras(context, tvdbId, background = background)
            ?.seasonImages
            ?.get(season)
            ?.takeIf { it.isNotBlank() }
    }

    // ── F12: local alias index ────────────────────────────────────────────

    private fun loadAliasEntries(context: Context): MutableList<TvdbAliasEntry> {
        val memKey = aliasMemKey(context)
        aliasMemory[memKey]?.let { return it }
        val out = ArrayList<TvdbAliasEntry>()
        val raw = runCatching { aliasPrefs(context).getString(KEY_ALIAS_INDEX, null) }.getOrNull()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val rows = JSONArray(raw)
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val tmdbId = row.optInt("tmdbId", 0)
                    val tvdbId = row.optInt("tvdbId", 0)
                    val name = row.optString("name").trim()
                    if (tmdbId <= 0 || tvdbId <= 0 || name.isEmpty()) continue
                    val aliases = ArrayList<String>()
                    val aliasRows = row.optJSONArray("aliases")
                    if (aliasRows != null) {
                        for (a in 0 until aliasRows.length()) {
                            aliasRows.optString(a).trim().takeIf { it.isNotEmpty() }
                                ?.let { aliases += it }
                        }
                    }
                    out += TvdbAliasEntry(
                        tmdbId = tmdbId,
                        tvdbId = tvdbId,
                        mediaType = row.optString("mediaType").ifEmpty { "series" },
                        canonicalName = name,
                        aliases = aliases
                    )
                }
            }
        }
        aliasMemory[memKey] = out
        return out
    }

    private fun saveAliasEntries(context: Context, entries: List<TvdbAliasEntry>) {
        val rows = JSONArray()
        entries.forEach { entry ->
            rows.put(
                JSONObject()
                    .put("tmdbId", entry.tmdbId)
                    .put("tvdbId", entry.tvdbId)
                    .put("mediaType", entry.mediaType)
                    .put("name", entry.canonicalName)
                    .put("aliases", JSONArray(entry.aliases))
            )
        }
        runCatching {
            aliasPrefs(context).edit().putString(KEY_ALIAS_INDEX, rows.toString()).apply()
        }
    }

    /**
     * F12: indexes a series already encountered on Detail. No crawl, no extra
     * request: only the extended record this Detail just fetched.
     */
    private fun indexAliases(context: Context, extras: TvdbSeriesExtras, tmdbId: Int?) {
        val tmdb = tmdbId?.takeIf { it > 0 } ?: extras.remoteTmdbId?.takeIf { it > 0 } ?: return
        val canonical = extras.name?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val aliases = extras.aliases.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
        val entries = loadAliasEntries(context)
        val existing = entries.firstOrNull { it.tvdbId == extras.tvdbId }
        val entry = TvdbAliasEntry(
            tmdbId = tmdb,
            tvdbId = extras.tvdbId,
            mediaType = extras.mediaType,
            canonicalName = canonical,
            aliases = aliases
        )
        if (existing == entry) return
        if (existing != null) entries.remove(existing)
        entries.add(entry)
        saveAliasEntries(context, entries)
    }

    /**
     * F12: local search hits from the alias index for [query]. The result shows
     * the canonical title and links to the TMDB id; an empty index answers
     * nothing, so search behaves exactly as before until a show was seen.
     */
    fun aliasHits(context: Context, query: String): List<TvdbAliasHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return loadAliasEntries(context)
            .filter { entry ->
                tvdbAliasMatches(q, entry.canonicalName, entry.aliases.map { TvdbAlias(it) })
            }
            .map { entry ->
                TvdbAliasHit(
                    tmdbId = entry.tmdbId,
                    tvdbId = entry.tvdbId,
                    mediaType = entry.mediaType,
                    canonicalName = entry.canonicalName,
                    matchedAlias = tvdbMatchedAlias(
                        q,
                        entry.canonicalName,
                        entry.aliases.map { TvdbAlias(it) }
                    )
                )
            }
    }

    /** Test hook: forgets the in-memory alias copy. */
    internal fun clearAliasMemoryForTest() {
        aliasMemory.clear()
    }
}

/** One local alias-index search hit (F12). */
internal data class TvdbAliasHit(
    val tmdbId: Int,
    val tvdbId: Int,
    val mediaType: String,
    val canonicalName: String,
    val matchedAlias: String? = null
)
