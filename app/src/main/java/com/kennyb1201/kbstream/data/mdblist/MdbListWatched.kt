package com.kennyb1201.kbstream.data.mdblist

/**
 * MDBList's watched snapshot, turned into the shape the watched-state layer
 * needs: episodes per show.
 *
 * The snapshot itself is a flat set of keys - `"tt1234567:2:5"` and
 * `"tmdb:456:2:5"` for the same episode, because the tracker writes an imdb key
 * and a tmdb key for every show it knows both ids for (see MdbListClient.addKey)
 * - so anything asking "what has this show watched?" had to prefix-scan the
 * whole set per show. That is fine once and pathological per poster, and the
 * watched-state preload runs for every visible poster.
 *
 * Both id forms are kept here rather than collapsed: a show is looked up by
 * whichever forms the caller knows (the same `tt...` / `tmdb:<n>` pair the app
 * resolves for its own history), and a tmdb-only entry still answers.
 */

/**
 * The snapshot's watched episodes, indexed by the show key each entry names.
 *
 * Malformed entries are skipped rather than guessed at: a key with no numeric
 * season/episode, or with a zero number (the sources' "no episode"), proves
 * nothing about progress, and counting it could make a show read as caught up
 * on evidence that does not exist.
 */
internal fun mdbListWatchedEpisodesByShow(
    episodeKeys: Set<String>
): Map<String, Set<Pair<Int, Int>>> {
    if (episodeKeys.isEmpty()) return emptyMap()

    val byShow = LinkedHashMap<String, MutableSet<Pair<Int, Int>>>()

    episodeKeys.forEach { key ->
        val parts = key.split(':')
        if (parts.size < 3) return@forEach

        val season = parts[parts.size - 2].toIntOrNull() ?: return@forEach
        val episode = parts[parts.size - 1].toIntOrNull() ?: return@forEach
        if (season <= 0 || episode <= 0) return@forEach

        val showKey = parts.dropLast(2).joinToString(":")
        if (showKey.isBlank()) return@forEach

        byShow.getOrPut(showKey) { linkedSetOf() } += season to episode
    }

    return byShow
}

/**
 * The NEXT-EPISODE leg's candidate set: the watched index, one entry per
 * SHOW, in the tracker's own order (spec 2026-11-29, G7).
 *
 * Two things this fixes, both in the leg's own key list:
 *
 *  - **The order is the index's, not the alphabet's.** The leg used to sort the
 *    raw key strings, which puts every `"tmdb:…"` form before every `"tt…"`
 *    one (`'m' < 't'`) and orders each form by id number - an order with no
 *    relationship to what was watched when. Trakt and BingeCat take their
 *    snapshots in the tracker's own order; this puts MDBList on the same
 *    footing. That order is the index's first-seen order, which the snapshot
 *    does NOT claim is recency: it carries no per-show time at all, and the
 *    shared builder deliberately invents no timestamp from row order.
 *  - **A show known under both id forms is ONE entry.** [aliases] is the
 *    snapshot's own `showIdAliases` (`"tmdb:<n>"` -> its `"tt…"` twin, the
 *    preferred identity everywhere else in the app), so a dual-form show no
 *    longer occupies two rows and its episodes are UNIONED across both forms -
 *    building from one form alone would undercount its progress and could point
 *    the card at an episode already watched.
 *
 * A show whose pairing the snapshot does not know keeps its own row: the leg's
 * downstream `dedupeTrackerNextEpisodeCards` is still the backstop for that
 * (old disk rows parse with an empty alias map).
 */
internal fun mdbListNextEpisodeShowIndex(
    episodeKeys: Set<String>,
    aliases: Map<String, String>
): Map<String, Set<Pair<Int, Int>>> {
    val byShow = mdbListWatchedEpisodesByShow(episodeKeys)
    if (byShow.isEmpty()) return byShow

    val byCanonical = LinkedHashMap<String, MutableSet<Pair<Int, Int>>>(byShow.size)
    for ((key, episodes) in byShow) {
        if (episodes.isEmpty()) continue
        val canonical =
            aliases[key]?.trim()?.takeIf { twin -> twin.isNotBlank() } ?: key
        byCanonical.getOrPut(canonical) { linkedSetOf() } += episodes
    }
    return byCanonical
}

/**
 * One show's watched episodes, from whichever of [showKeys] the index knows.
 *
 * The forms are unioned rather than tried in turn: a show the tracker lists
 * under both ids has its episodes split across the two - a device that only
 * ever pushed the tmdb id, say - and reading just one form would undercount the
 * show's progress.
 */
internal fun Map<String, Set<Pair<Int, Int>>>.watchedEpisodesFor(
    showKeys: List<String>
): Set<Pair<Int, Int>> {
    if (showKeys.isEmpty() || isEmpty()) return emptySet()

    val merged = linkedSetOf<Pair<Int, Int>>()

    showKeys.forEach { key ->
        val trimmed = key.trim()
        if (trimmed.isBlank()) return@forEach
        this[trimmed]?.let { merged += it }
    }

    return merged
}
