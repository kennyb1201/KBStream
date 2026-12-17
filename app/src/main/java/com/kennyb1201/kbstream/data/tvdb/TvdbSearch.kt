package com.kennyb1201.kbstream.data.tvdb

import java.util.Locale

/**
 * One title row from TVDB's `/search` endpoint (spec 2026-12-16, F1).
 *
 * Only `series` and `movie` rows reach this model; person/company/list rows are
 * dropped in the client parser. [imdbId] and [tmdbId] come from the row's
 * `remote_ids` array, so the common case needs no per-hit follow-up call.
 */
internal data class TvdbSearchHit(
    val tvdbId: Int,
    val type: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val year: Int? = null,
    val posterUrl: String? = null,
    val imdbId: String? = null,
    val tmdbId: Int? = null
)

/**
 * The result of one TVDB search leg. [Ok] carries an empty list for a real
 * "no matches" answer; failures and parks are never cached or mistaken for it.
 */
internal sealed interface TvdbSearchRead {
    data class Ok(val hits: List<TvdbSearchHit>) : TvdbSearchRead {
        /** True when served from the in-memory query cache; not part of equality. */
        internal var cached: Boolean = false
    }

    data object Failed : TvdbSearchRead
    data object Parked : TvdbSearchRead
    data object NotConfigured : TvdbSearchRead
}

/** Query normalization for the TVDB search cache: trim, lowercase, collapse spaces. */
internal fun normalizedTvdbSearchQuery(raw: String): String =
    raw.trim().lowercase(Locale.ROOT).replace(WHITESPACE_RUN, " ")

private val WHITESPACE_RUN = Regex("\\s+")

/** TVDB search TTL: six hours; availability of a title's aliases changes slowly. */
internal const val TVDB_SEARCH_CACHE_TTL_MS = 6L * 60L * 60L * 1000L

/** TVDB search cache cap. */
internal const val TVDB_SEARCH_CACHE_MAX = 50

/**
 * Small in-memory LRU for raw TVDB search hits (spec 2026-12-16, F1).
 *
 * Keyed by the normalized query, holds raw pre-filter/pre-merge hits only, and
 * caches negative answers too because an empty answer is a real answer. The
 * clock is injected for tests; [clear] is called on credential changes.
 */
internal class TvdbSearchCache(
    private val maxEntries: Int = TVDB_SEARCH_CACHE_MAX,
    private val ttlMillis: Long = TVDB_SEARCH_CACHE_TTL_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private class Entry(val hits: List<TvdbSearchHit>, val expiresAt: Long)

    private val entries = LinkedHashMap<String, Entry>(maxEntries + 1, 0.75f, true)

    fun get(query: String): List<TvdbSearchHit>? {
        val key = normalizedTvdbSearchQuery(query)
        val entry = entries[key] ?: return null
        if (clock() >= entry.expiresAt) {
            entries.remove(key)
            return null
        }
        return entry.hits
    }

    fun put(query: String, hits: List<TvdbSearchHit>) {
        val key = normalizedTvdbSearchQuery(query)
        entries.remove(key)
        entries[key] = Entry(hits, clock() + ttlMillis)
        while (entries.size > maxEntries) {
            val eldest = entries.keys.firstOrNull() ?: break
            entries.remove(eldest)
        }
    }

    fun clear() {
        entries.clear()
    }

    val size: Int get() = entries.size
}
