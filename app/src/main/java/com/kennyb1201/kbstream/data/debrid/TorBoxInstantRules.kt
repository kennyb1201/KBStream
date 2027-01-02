package com.kennyb1201.kbstream.data.debrid

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.domain.streamengine.CachedInstantPromotion

/**
 * The decisions round 2 of the TorBox Instant work needs, as pure rules.
 *
 * Round 2 only overlaps work with waits that already exist, so every decision
 * here answers one question the press has to make before it can start anything
 * early:
 *
 *  - **May this row be pre-minted?** (F1) A pre-mint is a resolve started during
 *    the fast-good grace, before the walk reaches the row. Kenny ruling
 *    2027-01-01 (Batch C): cached-only create-first is allowed here because
 *    `add_only_if_cached=true` can never add an uncached torrent.
 *  - **May these two rows race?** (F2) Two resolves at once is honest when both
 *    are cached hash rows in the same tier; cached-only create-first is allowed.
 *  - **Which hashes has this press not checked yet?** (F3) so the per-answer
 *    cached check cannot ask the same hash twice, and cannot grow past the
 *    scope the badge pass already covers.
 *
 * No I/O, no Context: the caller supplies what it already knows (the memo's
 * cached verdict, and whether a resolve of a row could create).
 */
internal object TorBoxInstantRules {

    /**
     * The most hashes one press may check during collection.
     *
     * The badge pass asks for a finished list's distinct hashes, which for a
     * deep season is a handful of 100-hash batches. This bounds the collection
     * to the same order, so the early checks cannot cost more than the pass
     * they front-run.
     */
    const val MAX_COLLECT_CHECKED = 400

    /**
     * Whether [head] - the row the fast-good window opened on - should be
     * resolved now, during the grace (F1).
     *
     * The caller has already proven it cached (it is what [AutoPlayQuality]
     * accepted), so the remaining question is whether there is anything to
     * resolve at all. A row with its own link, or a cloud row whose link is
     * minted from a file the viewer already owns, needs no pre-mint.
     */
    fun shouldPremint(head: Stream?): Boolean {
        if (head == null) return false
        if (!head.url.isNullOrBlank()) return false
        if (TorBoxCachedOnly.lookupHash(head.infoHash) == null) return false
        return true
    }

    /** The setting/may-create fence gates background registration. */
    fun shouldPremint(
        head: Stream?,
        mayCreate: (Stream) -> Boolean
    ): Boolean = shouldPremint(head) && head != null && mayCreate(head)

    /**
     * Whether the walk may resolve [first] and [second] at the same time (F2).
     *
     * Both have to be hash rows the account is proven to hold, in the same tier
     * ([CachedInstantPromotion.tierOf] - the F5 promotion tier). A harder row
     * must never win a race against the row the walk would have started, which
     * is why a tier crossing, a URL row, or a hash without a cached verdict
     * answers false. Cached-only create-first is allowed on either leg.
     */
    fun canRace(
        first: Stream?,
        second: Stream?,
        cachedHashes: Set<String>,
        preferredLanguage: String
    ): Boolean {
        if (first == null || second == null || first === second) return false
        // Both legs must be hash-only rows. A row that already carries its own
        // URL is not something the TorBox resolver can prepare: playableStream
        // skips it and answers null. Racing such a row against a hash row would
        // therefore abandon the URL row whenever the hash failed, and the walk
        // could open the picker while a playable link sat right behind it.
        if (!first.url.isNullOrBlank() || !second.url.isNullOrBlank()) return false
        if (!CachedInstantPromotion.isCachedHash(first, cachedHashes)) return false
        if (!CachedInstantPromotion.isCachedHash(second, cachedHashes)) return false
        return CachedInstantPromotion.tierOf(first, preferredLanguage) ==
            CachedInstantPromotion.tierOf(second, preferredLanguage)
    }

    /** The setting/may-create fence also gates the second racing leg. */
    fun canRace(
        first: Stream?,
        second: Stream?,
        cachedHashes: Set<String>,
        preferredLanguage: String,
        mayCreate: (Stream) -> Boolean
    ): Boolean = canRace(first, second, cachedHashes, preferredLanguage) &&
        first != null && second != null && mayCreate(first) && mayCreate(second)

    /**
     * The hashes in [rows] this press has not asked about yet (F3), in list
     * order, at most [limit] of them.
     *
     * Deduped on the same normalization the cached check itself uses
     * ([TorBoxCachedOnly.lookupHash]), so two add-ons serving the same torrent
     * cost one hash, not two.
     */
    fun freshHashes(
        rows: List<Stream>,
        alreadyAsked: Set<String>,
        limit: Int = MAX_COLLECT_CHECKED
    ): List<String> {
        if (rows.isEmpty() || limit <= 0) return emptyList()
        val out = LinkedHashSet<String>()
        for (row in rows) {
            val hash = TorBoxCachedOnly.lookupHash(row.infoHash) ?: continue
            if (hash in alreadyAsked) continue
            out += hash
            if (out.size >= limit) break
        }
        return out.toList()
    }
}
