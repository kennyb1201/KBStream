package com.kennyb1201.kbstream.ui.home

/**
 * The persisted flavor map's format and its rules - pure, so both are unit
 * tested rather than discovered on the TV.
 *
 * Format v2: `v2|<savedAtMs>|<negativeSavedAtMs>` followed by rows joined by
 * `\n`. A positive row is `<rawId>=<tmdbId>`; a negative row is `<rawId>=!`.
 * The two kinds have separate timestamps and lifetimes:
 *
 *  - positives live [TTL_MS] (14 days): a raw id that resolved to a TMDB show
 *    for months is still worth remembering, but an old blob is not trusted
 *    whole;
 *  - negatives live [NEGATIVE_TTL_MS] (7 days): these are only verdicts that
 *    name no title (`NotFound` / `Unresolvable`, never `Transient`), so a
 *    repaired id or an add-on fix can be retried after a week instead of being
 *    asked again on every cold launch forever.
 *
 * A stale section is dropped while the fresh one is kept. A blob from another
 * version, a damaged header, or an unparseable row is ignored as damage rather
 * than half-read. [MAX_ENTRIES] bounds both sections together at 2000.
 */
internal object FlavorMapRules {

    /** Bumped whenever the row shape changes; an older blob is ignored. */
    const val VERSION = 2

    /** A positive mapping older than this is re-asked one id at a time. */
    const val TTL_MS = 14L * 24 * 60 * 60 * 1000

    /** A negative verdict (NotFound/Unresolvable only) is trusted this long. */
    const val NEGATIVE_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** The most ids one profile's map may hold (positives + negatives). */
    const val MAX_ENTRIES = 2_000

    private const val ROW_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"
    private const val PAIR_SEPARATOR = "="
    private const val NEGATIVE_VALUE = "!"

    /**
     * One profile's persisted flavor verdicts plus the stamp of each section.
     * The maps hold only entries still fresh at decode time.
     */
    data class FlavorCache(
        val tmdbIds: Map<String, Int> = emptyMap(),
        val unresolvedIds: Set<String> = emptySet(),
        val savedAtMs: Long = 0L,
        val negativesSavedAtMs: Long = 0L
    )

    /** Serializes [map] for [profileId]'s key, newest entries last. */
    fun encode(map: Map<String, Int>, savedAtMs: Long): String =
        encode(
            FlavorCache(
                tmdbIds = cap(map),
                savedAtMs = savedAtMs
            )
        )

    /** Serializes both verdict kinds. Empty when there is nothing to store. */
    fun encode(cache: FlavorCache): String {
        val capped = capBoth(cache.tmdbIds, cache.unresolvedIds)
        if (capped.first.isEmpty() && capped.second.isEmpty()) return ""
        return buildString {
            append("v")
            append(VERSION)
            append(FIELD_SEPARATOR)
            append(if (capped.first.isNotEmpty()) cache.savedAtMs else 0L)
            append(FIELD_SEPARATOR)
            append(if (capped.second.isNotEmpty()) cache.negativesSavedAtMs else 0L)
            capped.first.forEach { (rawId, tmdbId) ->
                append(ROW_SEPARATOR)
                append(rawId)
                append(PAIR_SEPARATOR)
                append(tmdbId)
            }
            capped.second.forEach { rawId ->
                append(ROW_SEPARATOR)
                append(rawId)
                append(PAIR_SEPARATOR)
                append(NEGATIVE_VALUE)
            }
        }
    }

    /** The positive mapping a stored [blob] holds, or empty when untrusted. */
    fun decode(blob: String?, nowMs: Long): Map<String, Int> =
        decodeCache(blob, nowMs).tmdbIds

    /** Both verdict kinds that are still fresh at [nowMs]. */
    fun decodeCache(blob: String?, nowMs: Long): FlavorCache {
        val text = blob?.takeIf { it.isNotBlank() } ?: return FlavorCache()
        val lines = text.split(ROW_SEPARATOR)
        if (lines.size < 2) return FlavorCache()
        val header = lines[0].split(FIELD_SEPARATOR)
        if (header.size < 3) return FlavorCache()
        if (header[0] != "v$VERSION") return FlavorCache()
        val savedAtMs = header[1].toLongOrNull() ?: return FlavorCache()
        val negativeSavedAtMs = header[2].toLongOrNull() ?: return FlavorCache()
        val positiveFresh = isFresh(savedAtMs, nowMs, TTL_MS)
        val negativeFresh = isFresh(negativeSavedAtMs, nowMs, NEGATIVE_TTL_MS)
        val positives = LinkedHashMap<String, Int>()
        val negatives = LinkedHashSet<String>()
        lines.drop(1).forEach { row ->
            if (row.isBlank()) return@forEach
            val splitAt = row.lastIndexOf(PAIR_SEPARATOR)
            if (splitAt <= 0) return@forEach
            val rawId = row.substring(0, splitAt).trim()
            val value = row.substring(splitAt + 1).trim()
            if (rawId.isEmpty()) return@forEach
            if (value == NEGATIVE_VALUE) {
                if (negativeFresh) negatives[rawId] = true
            } else {
                val tmdbId = value.toIntOrNull()
                if (tmdbId != null && tmdbId > 0 && positiveFresh) positives[rawId] = tmdbId
            }
        }
        val capped = capBoth(positives, negatives)
        return FlavorCache(
            tmdbIds = capped.first,
            unresolvedIds = capped.second,
            savedAtMs = savedAtMs,
            negativesSavedAtMs = negativeSavedAtMs
        )
    }

    /**
     * What the next launch should read: [known] with [fresh]'s answers on top,
     * capped like [encode].
     *
     * Fresh wins on a repeated id - a re-resolve is newer evidence than the
     * stored row - and keeps its place at the end, so the cap drops the ids this
     * device resolved longest ago.
     */
    fun merge(known: Map<String, Int>, fresh: Map<String, Int>): Map<String, Int> {
        val merged = LinkedHashMap<String, Int>(known)
        fresh.forEach { (rawId, tmdbId) ->
            if (rawId.isNotBlank() && tmdbId > 0) {
                merged.remove(rawId)
                merged[rawId] = tmdbId
            }
        }
        return cap(merged)
    }

    /** Same newest-wins merge for negative verdicts. */
    fun mergeUnresolved(known: Set<String>, fresh: Set<String>): Set<String> {
        val merged = LinkedHashSet<String>(known)
        fresh.forEach { rawId ->
            if (rawId.isNotBlank()) {
                merged.remove(rawId)
                merged.add(rawId)
            }
        }
        return merged
    }

    /**
     * True when a section's stamp is old enough that a skip-equal save must
     * rewrite it anyway. Half the TTL keeps every entry from expiring together
     * on the same day (the day-15 full re-ask cliff). A document from the
     * future is also refreshed, because decode will not trust it.
     */
    fun needsRefresh(savedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean {
        val age = nowMs - savedAtMs
        return age < 0L || age >= ttlMs / 2
    }

    private fun isFresh(savedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean {
        val age = nowMs - savedAtMs
        return age >= 0L && age <= ttlMs
    }

    private fun cap(map: Map<String, Int>): Map<String, Int> {
        if (map.size <= MAX_ENTRIES) return map
        return LinkedHashMap<String, Int>(map.size).apply {
            map.entries.drop(map.size - MAX_ENTRIES).forEach { (key, value) -> put(key, value) }
        }
    }

    private fun capBoth(
        positives: Map<String, Int>,
        negatives: Set<String>
    ): Pair<Map<String, Int>, Set<String>> {
        val total = positives.size + negatives.size
        if (total <= MAX_ENTRIES) return positives to negatives
        var drop = total - MAX_ENTRIES
        val outPositives = LinkedHashMap<String, Int>()
        positives.forEach { (key, value) ->
            if (drop > 0) {
                drop -= 1
            } else {
                outPositives[key] = value
            }
        }
        val outNegatives = LinkedHashSet<String>()
        negatives.forEach { key ->
            if (drop > 0) {
                drop -= 1
            } else {
                outNegatives.add(key)
            }
        }
        return outPositives to outNegatives
    }
}
