package com.kennyb1201.kbstream.ui.home

/**
 * The persisted flavor map's format and its rules - pure, so both are unit
 * tested rather than discovered on the TV.
 *
 * Format: `v1|<savedAtMs>|<rawId>=<tmdbId>` rows joined by `\n`. A blob from
 * another version, a blob older than [TTL_MS], or a row that does not parse is
 * dropped WHOLE rather than half-read: an id resolved months ago could name a
 * different show by now (a recycled IMDb id is rare, a wrong grouping is not),
 * and re-asking one season is cheaper than drawing the wrong show's cards.
 *
 * [MAX_ENTRIES] bounds the blob: the walk reads the whole completed history, so
 * a long-lived profile's map would otherwise grow without limit. The cap keeps
 * the MOST RECENTLY resolved ids, because those are the shows a viewer's
 * history is still about.
 */
internal object FlavorMapRules {

    /** Bumped whenever the row shape changes; an older blob is ignored. */
    const val VERSION = 1

    /** A mapping older than this is re-asked one id at a time. */
    const val TTL_MS = 14L * 24 * 60 * 60 * 1000

    /** The most ids one profile's map may hold. */
    const val MAX_ENTRIES = 2_000

    private const val ROW_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"
    private const val PAIR_SEPARATOR = "="

    /** Serializes [map] for [profileId]'s key, newest entries last. */
    fun encode(map: Map<String, Int>, savedAtMs: Long): String {
        val kept = cap(map)
        if (kept.isEmpty()) return ""
        return buildString {
            append("v")
            append(VERSION)
            append(FIELD_SEPARATOR)
            append(savedAtMs)
            kept.forEach { (rawId, tmdbId) ->
                append(ROW_SEPARATOR)
                append(rawId)
                append(PAIR_SEPARATOR)
                append(tmdbId)
            }
        }
    }

    /** The mapping a stored [blob] holds, or empty when it cannot be trusted. */
    fun decode(blob: String?, nowMs: Long): Map<String, Int> {
        val text = blob?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val lines = text.split(ROW_SEPARATOR)
        if (lines.size < 2) return emptyMap()
        val header = lines[0].split(FIELD_SEPARATOR)
        if (header.size < 2) return emptyMap()
        if (header[0] != "v$VERSION") return emptyMap()
        val savedAtMs = header[1].toLongOrNull() ?: return emptyMap()
        val age = nowMs - savedAtMs
        // A future timestamp is a clock that moved, not a fresh mapping.
        if (age < 0L || age > TTL_MS) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        lines.drop(1).forEach { row ->
            if (row.isBlank()) return@forEach
            val splitAt = row.lastIndexOf(PAIR_SEPARATOR)
            if (splitAt <= 0) return@forEach
            val rawId = row.substring(0, splitAt).trim()
            val tmdbId = row.substring(splitAt + 1).trim().toIntOrNull()
            if (rawId.isEmpty() || tmdbId == null || tmdbId <= 0) return@forEach
            out[rawId] = tmdbId
        }
        return cap(out)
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

    private fun cap(map: Map<String, Int>): Map<String, Int> {
        if (map.size <= MAX_ENTRIES) return map
        return LinkedHashMap<String, Int>(map.size).apply {
            map.entries.drop(map.size - MAX_ENTRIES).forEach { (key, value) -> put(key, value) }
        }
    }
}
