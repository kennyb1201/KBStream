package com.kennyb1201.kbstream.data.anime

/**
 * Pure season-aware anime progress rules (spec 2026-12-16, F2).
 *
 * No Android and no network so every decision can be pinned by JVM tests:
 * cache identity per season, candidate matching, monotonic progress, and
 * completion against the entry's own episode total.
 */
internal object AnimeSeasonRules {

    /** One catalogue entry offered for a season match. */
    data class SeasonCandidate(
        val id: String,
        val titles: List<String>,
        val episodes: Int? = null,
        val seasonYear: Int? = null,
        val format: String? = null,
        /** Explicit season from a relation chain, when the caller knows it. */
        val explicitSeason: Int? = null
    )

    /** Cache key: normalized title plus season, year and count when known. */
    fun cacheKey(
        normalizedTitle: String,
        season: Int,
        seasonYear: Int? = null,
        seasonEpisodeCount: Int? = null
    ): String =
        "$normalizedTitle|s${season.coerceAtLeast(1)}|y${seasonYear ?: 0}|e${seasonEpisodeCount ?: 0}"

    /**
     * Progress never regresses: a write is max(existing known progress, new).
     * An explicit unmark is the one caller allowed to lower it, and calls the
     * unmark path rather than this rule.
     */
    fun maxProgress(existing: Int?, incoming: Int): Int =
        maxOf(existing ?: 0, incoming.coerceAtLeast(0))

    /** The total used to decide COMPLETED: the entry's own episodes first. */
    fun entryTotal(entryEpisodes: Int?, fallback: Int?): Int? =
        entryEpisodes?.takeIf { it > 0 } ?: fallback?.takeIf { it > 0 }

    /** True only when progress reaches this entry's known total. */
    fun isCompleted(progress: Int, entryTotal: Int?): Boolean =
        entryTotal != null && entryTotal > 0 && progress >= entryTotal

    /**
     * The season number a title carries as a suffix ("Show Season 2",
     * "Show 2nd Season", "Show Part 2"), or null.
     */
    fun seasonMarker(rawTitle: String?): Int? {
        val words = rawTitle.orEmpty()
            .lowercase()
            .replace(":", " ")
            .replace("-", " ")
            .split(' ')
            .map { it.filter { ch -> ch.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        for (index in 0 until words.size) {
            val word = words[index]
            if (word == "season" || word == "part" || word == "cour") {
                val next = words.getOrNull(index + 1)?.toIntOrNull()
                if (next != null && next > 0) return next
            }
            val ordinal = when (word) {
                "1st" -> 1
                "2nd" -> 2
                "3rd" -> 3
                "4th" -> 4
                "5th" -> 5
                "6th" -> 6
                "7th" -> 7
                "8th" -> 8
                "9th" -> 9
                "10th" -> 10
                else -> null
            }
            if (ordinal != null && words.getOrNull(index + 1) == "season") return ordinal
        }
        return null
    }

    /** Whether any title of [candidate] names [baseTitle] (optionally with a suffix). */
    private fun titleMatchesBase(candidate: SeasonCandidate, baseTitle: String): Boolean {
        val base = normalizeAnimeTitle(baseTitle)
        if (base.isEmpty()) return false
        return candidate.titles.any { raw ->
            val normalized = normalizeAnimeTitle(raw)
            normalized == base || normalized.startsWith(base)
        }
    }

    /**
     * Picks the one candidate that names [season] for [baseTitle], or null when
     * none or more than one remain (ambiguous means no write, never a guess onto
     * season 1).
     */
    fun pickSeasonCandidate(
        candidates: List<SeasonCandidate>,
        baseTitle: String,
        season: Int,
        seasonYear: Int? = null,
        seasonEpisodeCount: Int? = null
    ): SeasonCandidate? {
        if (season <= 1) {
            val exact = candidates.filter { candidate ->
                candidate.titles.any { raw -> normalizeAnimeTitle(raw) == normalizeAnimeTitle(baseTitle) }
            }
            return exact.singleOrNull() ?: candidates.filter { titleMatchesBase(it, baseTitle) }.singleOrNull()
        }
        var matching = candidates.filter { candidate ->
            if (!titleMatchesBase(candidate, baseTitle)) return@filter false
            val explicit = candidate.explicitSeason
            val marker = candidate.titles.mapNotNull { seasonMarker(it) }.maxOrNull()
            when {
                explicit != null -> explicit == season
                marker != null -> marker == season
                else -> true
            }
        }
        if (seasonEpisodeCount != null && seasonEpisodeCount > 0) {
            val byCount = matching.filter { it.episodes == seasonEpisodeCount }
            if (byCount.isNotEmpty()) matching = byCount
        }
        if (seasonYear != null && seasonYear > 0) {
            val byYear = matching.filter { it.seasonYear == seasonYear }
            if (byYear.isNotEmpty()) matching = byYear
        }
        val distinct = matching.distinctBy { it.id }
        return if (distinct.size == 1) distinct.single() else null
    }
}
