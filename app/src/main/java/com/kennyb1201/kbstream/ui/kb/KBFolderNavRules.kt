package com.kennyb1201.kbstream.ui.kb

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
