package com.kennyb1201.kbstream.ui.kb

import com.kennyb1201.kbstream.data.kb.KBContentItem
import com.kennyb1201.kbstream.data.kb.kbBadgeItemKey
import com.kennyb1201.kbstream.data.library.LibraryIds
import com.kennyb1201.kbstream.data.watched.WatchedStatusKeys

/**
 * The route id a KB-folder tile opens, from the ids a folder item can offer
 * (spec 2026-11-30, audit L3).
 *
 * The bug this closes: an add-on item arrives with `tmdbId = null` and an id the
 * old inline chain could not read unless it was `tmdb:<n>` or a bare number, so
 * a `tvdb:<n>` item badged (the badge pass resolves it through
 * `/find external_source=tvdb_id`) and then did nothing on tap. The pass already
 * files that answer under the item's key, so the route is this rule's job rather
 * than a second resolution's.
 *
 * Precedence, unchanged for every id the old chain handled: the resolved IMDb id
 * (a Detail page prefers it), then the item's own TMDB id, then the TMDB id the
 * badge pass resolved from its raw id, then the raw id itself when it is already
 * a route id. Null means nothing has resolved this item yet - the press stays the
 * no-op it is today (fail closed, never a guess).
 */
internal fun kbFolderRouteId(
    imdbId: String?,
    tmdbId: Int?,
    resolvedTmdbId: Int?,
    rawId: String
): String? =
    imdbId?.takeIf { it.isNotBlank() }
        ?: tmdbId?.let { WatchedStatusKeys.tmdbKeyId(it) }
        ?: resolvedTmdbId?.let { WatchedStatusKeys.tmdbKeyId(it) }
        ?: rawId.takeIf { id -> id.startsWith("tmdb:") || id.all(Char::isDigit) }

/**
 * The id a KB-folder menu's mark-watched / mark-unwatched keys its write under.
 *
 * The resolved IMDb id when there is one; otherwise the `tmdb:<n>` flavor the
 * badges read - which for an add-on item is the id the badge pass resolved, not
 * the raw `tvdb:<n>` id nothing keys under. Null means no key the badges know:
 * the toggle stays the no-op it is today, rather than writing a mark nothing
 * reads back.
 */
internal fun kbFolderWatchKeyId(imdbId: String?, tmdbId: Int?): String? =
    imdbId?.takeIf { it.isNotBlank() }
        ?: tmdbId?.let { WatchedStatusKeys.tmdbKeyId(it) }

/** The normalized media type a KB item's watched keys and cache entries use. */
internal fun kbFolderNormalizedType(raw: String?): String =
    when (raw?.lowercase()) {
        "series", "tv" -> "series"
        "movie" -> "movie"
        else -> raw?.lowercase().orEmpty()
    }

/**
 * The TMDB id a KB card resolves to for badges and the menu: its own id first,
 * an explicit `tmdb:` raw id second, then the id the folder's add-on badge pass
 * filed for its raw id (for example `tvdb:<n>`).
 */
internal fun kbFolderResolvedTmdbId(
    item: KBContentItem,
    normalizedType: String,
    resolvedTmdbIds: Map<String, Int>
): Int? =
    item.tmdbId
        ?: LibraryIds.split(item.id).tmdbId
        ?: resolvedTmdbIds[kbBadgeItemKey(item.id, normalizedType)]

/**
 * Every watched-status key candidate a KB card can match, in the same order
 * the folder ViewModel's watched sets use. An add-on `tt` item contributes its
 * own IMDb key; a TMDB item (or an add-on item whose raw id resolved to one)
 * contributes the resolved IMDb flavor and its own `tmdb:<n>` flavor.
 */
internal fun kbFolderWatchedKeys(
    item: KBContentItem,
    resolvedIds: Map<String, String>,
    resolvedTmdbIds: Map<String, Int> = emptyMap()
): List<String> {
    val type = kbFolderNormalizedType(item.type)
    val keys = mutableListOf<String>()
    item.id.takeIf { it.startsWith("tt") }?.let { imdbId ->
        keys += WatchedStatusKeys.key(imdbId, type)
    }
    val tmdbId = kbFolderResolvedTmdbId(item, type, resolvedTmdbIds)
    if (tmdbId != null) {
        resolvedIds["$type::$tmdbId"]?.let { imdbId ->
            keys += WatchedStatusKeys.key(imdbId, type)
        }
        keys += WatchedStatusKeys.key(WatchedStatusKeys.tmdbKeyId(tmdbId), type)
    }
    return keys.distinct()
}

/**
 * The real (IMDb, TMDB) identity a KB card hands to Library / Hide actions.
 * Unknown raw schemes stay on the IMDb side for local library rows, except a
 * `tvdb:` id, which is bridged through the resolved TMDB id instead.
 */
internal fun kbFolderLibraryIdentity(
    item: KBContentItem,
    normalizedType: String,
    resolvedIds: Map<String, String>,
    resolvedTmdbIds: Map<String, Int>
): Pair<String?, Int?> {
    val ids = LibraryIds.split(item.id)
    val tmdbId = kbFolderResolvedTmdbId(item, normalizedType, resolvedTmdbIds)
    val imdbId = ids.imdbId
        ?.takeUnless { it.startsWith("tvdb:", ignoreCase = true) }
        ?: tmdbId?.let { resolvedIds["$normalizedType::$it"] }
    return imdbId to tmdbId
}
