package com.kennyb1201.kbstream.data.kb

/**
 * The badge pass for a KB folder's ADDON items (spec 2026-11-30, F1), as pure
 * rules.
 *
 * A KB folder's badge computation has two branches: a raw `tt…` id read from
 * the watch cache, and a TMDB id resolved through `WatchedStatusKeys`. An addon
 * catalog item has neither - the loader maps the catalog meta's id verbatim and
 * sets `tmdbId = null` - so a purely addon-sourced folder drew no markers at
 * all, on the first screen included, while the same films badged on a
 * TMDB-sourced folder. Kenny's JSON mixes the two per folder, which is why the
 * two symptoms tracked together.
 *
 * The id an addon catalog hands out can name a TMDB title three ways, and this
 * file says which is which:
 *
 *  - `tmdb:<n>` or a bare number - TMDB's own id, no network;
 *  - `tt…` - IMDb's, resolved through `/find external_source=imdb_id`;
 *  - `tvdb:<n>` - TVDB's, resolved through `/find external_source=tvdb_id`.
 *
 * Anything else names nothing TMDB can be asked about, so it is left alone
 * (fail-closed: no key, no badge, no request) - never guessed at.
 */

/** One addon item's raw id and its NORMALIZED media type (`movie` / `series`). */
internal data class KBBadgeCandidate(val rawId: String, val mediaType: String)

/** One addon item that can be given a TMDB id, and how. */
internal data class KBBadgeTarget(
    /** The item's own key (`<type>::<raw id>`), which the resolved id is filed under. */
    val itemKey: String,
    val rawId: String,
    val mediaType: String,
    /** The TMDB id the raw id names directly: nothing to ask. */
    val tmdbId: Int? = null,
    /** The external id to send to `/find`, when the raw id does not name a TMDB id. */
    val externalId: String? = null,
    /** The `/find` `external_source` for [externalId]: `imdb_id` or `tvdb_id`. */
    val externalSource: String? = null
)

/**
 * One pass's work: the `tt` keys to warm in the folder's cache, and the items
 * that still need a TMDB id.
 */
internal data class KBBadgePlan(
    /**
     * `(id, type)` pairs to preload as they are (F1.3).
     *
     * A well-formed `tt` id is already a watched-status key - the cache read is
     * flavor-blind - and nothing in this path ever stored an addon item's key,
     * which is why Branch A never fired for one. Warming these is the cheap
     * half: it badges whether or not the resolution below is capped out, fails,
     * or is still in flight.
     */
    val imdbKeys: List<Pair<String, String>>,
    /** Items whose TMDB id is named directly or has to be resolved (F1.1). */
    val targets: List<KBBadgeTarget>
)

/** The per-pass cap, matching the TMDB→IMDb batch's own `.take(300)`. */
internal const val KB_BADGE_TARGET_LIMIT = 300

/** The item key a resolved TMDB id is filed under: `<type>::<raw id>`. */
internal fun kbBadgeItemKey(rawId: String, mediaType: String): String =
    mediaType.trim().lowercase() + "::" + rawId.trim()

/**
 * The TMDB id a raw addon id names directly, or null when it names none.
 *
 * `tmdb:<n>` is explicit; a bare number is TMDB by the same convention KB
 * exports use for catalog items (the loader's own note: an addon meta is
 * "keyed by its own IMDB / \"tmdb:\" id").
 */
internal fun tmdbIdNamedBy(rawId: String): Int? {
    val id = rawId.trim()
    if (id.startsWith("tmdb:", ignoreCase = true)) {
        return id.substringAfter(':').toIntOrNull()?.takeIf { it > 0 }
    }
    return id.toIntOrNull()?.takeIf { it > 0 }
}

/** The TVDB id a raw `tvdb:<n>` addon id names, or null. */
internal fun tvdbIdNamedBy(rawId: String): String? =
    rawId.trim()
        .takeIf { it.startsWith("tvdb:", ignoreCase = true) }
        ?.substringAfter(':')
        ?.trim()
        ?.takeIf { id -> id.isNotEmpty() && id.all { char -> char.isDigit() } }

/** The IMDb id a raw `tt…` addon id names, or null when it is not well formed. */
internal fun imdbIdNamedBy(rawId: String): String? {
    val id = rawId.trim()
    if (!id.startsWith("tt", ignoreCase = true)) return null
    val digits = id.substring(2)
    return id.takeIf { digits.isNotEmpty() && digits.all { char -> char.isDigit() } }
}

/**
 * Plans one pass over [candidates]: the `tt` keys to warm, and the ids to turn
 * into a TMDB id.
 *
 * [limit] bounds the TARGETS, not the warm keys: the cap exists for the network
 * the resolution costs (one `/find` per uncached id), and a `tt` preload is a
 * local cache write. A folder with more target items than the cap badges the
 * first [limit] in this pass - the same parity TMDB items already live under -
 * and the rest are picked up by a later pass (a page append re-runs this).
 */
internal fun planKbBadgePass(
    candidates: List<KBBadgeCandidate>,
    limit: Int = KB_BADGE_TARGET_LIMIT
): KBBadgePlan {
    val imdbKeys = ArrayList<Pair<String, String>>(candidates.size)
    val targets = ArrayList<KBBadgeTarget>(minOf(candidates.size, limit))
    val seenKeys = HashSet<String>(candidates.size * 2)
    val seenImdb = HashSet<String>(candidates.size * 2)

    for (candidate in candidates) {
        val raw = candidate.rawId.trim()
        if (raw.isEmpty()) continue
        val mediaType = candidate.mediaType.trim().lowercase()
        if (mediaType.isEmpty()) continue

        val imdbId = imdbIdNamedBy(raw)
        if (imdbId != null && seenImdb.add("$mediaType::$imdbId")) {
            imdbKeys += imdbId to mediaType
        }

        if (targets.size >= limit) continue
        val key = kbBadgeItemKey(raw, mediaType)
        if (!seenKeys.add(key)) continue
        val target = badgeTargetFor(key, raw, mediaType) ?: continue
        targets += target
    }

    return KBBadgePlan(imdbKeys = imdbKeys, targets = targets)
}

/** The target one raw id makes, or null when it names nothing to resolve. */
private fun badgeTargetFor(itemKey: String, rawId: String, mediaType: String): KBBadgeTarget? {
    tmdbIdNamedBy(rawId)?.let { tmdbId ->
        return KBBadgeTarget(itemKey = itemKey, rawId = rawId, mediaType = mediaType, tmdbId = tmdbId)
    }
    tvdbIdNamedBy(rawId)?.let { tvdbId ->
        return KBBadgeTarget(
            itemKey = itemKey,
            rawId = rawId,
            mediaType = mediaType,
            externalId = tvdbId,
            externalSource = "tvdb_id"
        )
    }
    imdbIdNamedBy(rawId)?.let { imdbId ->
        return KBBadgeTarget(
            itemKey = itemKey,
            rawId = rawId,
            mediaType = mediaType,
            externalId = imdbId,
            externalSource = "imdb_id"
        )
    }
    return null
}
