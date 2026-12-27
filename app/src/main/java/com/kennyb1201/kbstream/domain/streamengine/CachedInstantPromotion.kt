package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream

/**
 * Moves a TorBox-cached row ahead of an equal row in the same tier, for the
 * source walk only (spec F5).
 *
 * Ranker order is a claim about a file: quality, playability, language, and
 * whether the add-on says it is cached. The one thing it cannot see is the
 * viewer's OWN account, and that is the fact that decides which of two equal
 * rows starts now: a hash TorBox already holds is a link away, its neighbour is
 * a torrent hunt in the worst case. Autoplay walks the list from the head and
 * spends a bounded number of resolves (`AutoplayWalk.MAX_RESOLVE_ATTEMPTS`), so
 * an uncached row two places early can eat the budget the cached one needed.
 *
 * Three limits, all deliberate:
 *
 *  - **Within a tier only.** A row is promoted past rows of its OWN tier - same
 *    declared resolution, same language class, same known-bad verdict - never
 *    past a better one. A cached 720p never passes an uncached 1080p.
 *  - **The picker is not touched.** This reorders the walk's candidate list, and
 *    only that: the list on screen keeps the order the picker published, so a
 *    viewer's focus does not jump when a cached answer lands.
 *  - **Cached hash rows only.** A url-bearing row has nothing to wait for; a
 *    hash row without a cached verdict is not known to be faster than its
 *    neighbour and keeps its place.
 *
 * Pure: handed the set [com.kennyb1201.kbstream.data.debrid.TorBoxClient]
 * already answered, so the rule is unit tested rather than discovered on a TV.
 */
internal object CachedInstantPromotion {

    /**
     * [streams] with cached hash rows moved to the front of their own tier run.
     *
     * Identity is kept: the same objects come back, reordered, because the walk
     * and the player's source list are matched by reference (see
     * `AutoplayWalk`).
     */
    fun promote(
        streams: List<Stream>,
        cachedHashes: Set<String>,
        preferredLanguage: String
    ): List<Stream> {
        if (cachedHashes.isEmpty() || streams.size < 2) return streams
        val out = ArrayList<Stream>(streams.size)
        var index = 0
        while (index < streams.size) {
            val tier = tierOf(streams[index], preferredLanguage)
            var end = index + 1
            while (end < streams.size && tierOf(streams[end], preferredLanguage) == tier) end++
            val run = streams.subList(index, end)
            val cachedFirst = run.filter { isCachedHash(it, cachedHashes) }
            if (cachedFirst.isEmpty()) {
                out += run
            } else {
                out += cachedFirst
                out += run.filterNot { isCachedHash(it, cachedHashes) }
            }
            index = end
        }
        // The same objects in the same order is the answer for a list that was
        // already in it, so a caller can keep the list it passed in.
        return if (out.indices.all { out[it] === streams[it] }) streams else out
    }

    /** Whether [stream] is a hash row this account already holds. */
    fun isCachedHash(stream: Stream, cachedHashes: Set<String>): Boolean {
        // Batch D4: proof is the hash, not the absence of a URL. A proven
        // cached row with a resolved URL is still proven cached.
        val hash = StreamDedup.normalizeHash(stream.infoHash) ?: return false
        return hash.isNotEmpty() && cachedHashes.any { raw ->
            (StreamDedup.normalizeHash(raw) ?: raw.trim().lowercase()) == hash
        }
    }

    /**
     * The facts a promotion may not cross: declared resolution, the language
     * class the ranker scores, and the known-bad verdict.
     */
    fun tierOf(stream: Stream, preferredLanguage: String): List<Int> = listOf(
        StreamRanker.resolutionRank(stream),
        StreamRanker.languageClass(stream, preferredLanguage),
        if (StreamRanker.isKnownBadStream(stream, preferredLanguage)) 1 else 0
    )
}
