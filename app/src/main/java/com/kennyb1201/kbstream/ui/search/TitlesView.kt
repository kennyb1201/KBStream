package com.kennyb1201.kbstream.ui.search

import com.kennyb1201.kbstream.data.library.TasteSignals

/**
 * Which half of the merged Titles rail the viewer is looking at.
 *
 * The rail merges TMDB's movie and TV results into one list, so a search for
 * "star" shows films and series interleaved with no way to say "only films".
 * This is a VIEW of the merged list, not a second query: switching it re-reads
 * what is already loaded and never re-fetches.
 */
enum class TitleTypeFilter {
    ALL,
    MOVIES,
    SERIES
}

/**
 * How the Titles rail is ordered.
 *
 * [BEST_MATCH] is the order the rail has always used
 * ([searchTitleOrder]): match quality, then newest year, then the viewer's
 * taste, then the name. [NEWEST] and [AZ] are the viewer's own orderings and
 * deliberately ignore taste - see [sortTitles].
 */
enum class TitleSort {
    BEST_MATCH,
    NEWEST,
    OLDEST,
    RATING,
    AZ
}

/** Whether [type] belongs to [filter]. */
internal fun titleMatchesFilter(
    type: String,
    filter: TitleTypeFilter
): Boolean = when (filter) {
    TitleTypeFilter.ALL -> true
    // TMDB's movie wave carries "movie"; every other type this rail can hold
    // is television ("series", and an add-on's "tv" spelling). Asking "is it
    // NOT a movie" rather than "is it exactly series" keeps a future spelling
    // of the TV type from matching neither chip and vanishing from both.
    TitleTypeFilter.MOVIES -> type.trim().equals("movie", ignoreCase = true)
    TitleTypeFilter.SERIES -> !type.trim().equals("movie", ignoreCase = true)
}

/** The merged list, narrowed to [filter]. */
internal fun filterTitlesByType(
    items: List<SearchTitleResult>,
    filter: TitleTypeFilter
): List<SearchTitleResult> =
    if (filter == TitleTypeFilter.ALL) items else items.filter { titleMatchesFilter(it.type, filter) }

/**
 * [items] in the order [sort] asks for.
 *
 * Taste is passed only to [TitleSort.BEST_MATCH]. That is the whole rule of F5:
 * the viewer's taste is a TIEBREAK inside the relevance order, never an
 * ordering of its own - a "newest first" list that put a liked 1994 film above
 * a 2026 one would not be newest first.
 */
internal fun sortTitles(
    items: List<SearchTitleResult>,
    sort: TitleSort,
    lowerQuery: String,
    taste: TasteSignals.Snapshot = TasteSignals.Snapshot()
): List<SearchTitleResult> = when (sort) {
    TitleSort.BEST_MATCH -> items.sortedWith(searchTitleOrder(lowerQuery, taste))
    TitleSort.NEWEST -> items.sortedWith(newestTitleOrder(lowerQuery))
    TitleSort.OLDEST -> items.sortedWith(oldestTitleOrder(lowerQuery))
    TitleSort.RATING -> items.sortedWith(ratingTitleOrder(lowerQuery))
    TitleSort.AZ -> items.sortedWith(alphabeticalTitleOrder(lowerQuery))
}

/**
 * Newest first, with a title TMDB has no date for sorted LAST rather than
 * first: an unknown year is not the newest one, and letting it lead would put
 * the least informative cards at the head of the rail.
 *
 * Match quality breaks equal years, so two 2024 hits still read best-first;
 * the name is the last tiebreak, which keeps the order stable between
 * recompositions.
 */
internal fun newestTitleOrder(lowerQuery: String): Comparator<SearchTitleResult> {
    // The fallback used to re-read both scores and lowercased names inside every
    // comparison. Identity-keyed caches make each one a once-per-item answer.
    val scores = java.util.IdentityHashMap<SearchTitleResult, Int>()
    val lowerNames = java.util.IdentityHashMap<SearchTitleResult, String>()
    return Comparator { a, b ->
        val yearA = a.year
        val yearB = b.year
        when {
            yearA != null && yearB == null -> -1
            yearA == null && yearB != null -> 1
            yearA != null && yearB != null && yearA != yearB -> yearB.compareTo(yearA)
            else -> {
                val score = scores.getOrPut(b) { searchMatchScore(lowerQuery, b.name) }
                    .compareTo(scores.getOrPut(a) { searchMatchScore(lowerQuery, a.name) })
                if (score != 0) {
                    score
                } else {
                    lowerNames.getOrPut(a) { a.name.lowercase() }
                        .compareTo(lowerNames.getOrPut(b) { b.name.lowercase() })
                }
            }
        }
    }
}

/** Oldest first, unknown years last. */
internal fun oldestTitleOrder(lowerQuery: String): Comparator<SearchTitleResult> {
    val lowerNames = java.util.IdentityHashMap<SearchTitleResult, String>()
    return Comparator { a, b ->
        val yearA = a.year
        val yearB = b.year
        when {
            yearA != null && yearB == null -> -1
            yearA == null && yearB != null -> 1
            yearA != null && yearB != null && yearA != yearB -> yearA.compareTo(yearB)
            else -> lowerNames.getOrPut(a) { foldSearchName(a.name) }
                .compareTo(lowerNames.getOrPut(b) { foldSearchName(b.name) })
        }
    }
}

/** Highest rating first, unrated last, then newest and name. */
internal fun ratingTitleOrder(lowerQuery: String): Comparator<SearchTitleResult> {
    val lowerNames = java.util.IdentityHashMap<SearchTitleResult, String>()
    return Comparator { a, b ->
        val ratingA = a.rating
        val ratingB = b.rating
        when {
            ratingA != null && ratingB == null -> -1
            ratingA == null && ratingB != null -> 1
            ratingA != null && ratingB != null && ratingA != ratingB -> ratingB.compareTo(ratingA)
            else -> {
                val yearA = a.year
                val yearB = b.year
                when {
                    yearA != null && yearB == null -> -1
                    yearA == null && yearB != null -> 1
                    yearA != null && yearB != null && yearA != yearB -> yearB.compareTo(yearA)
                    else -> lowerNames.getOrPut(a) { foldSearchName(a.name) }
                        .compareTo(lowerNames.getOrPut(b) { foldSearchName(b.name) })
                }
            }
        }
    }
}

/**
 * A-Z by name, case-insensitively, with match quality as the tiebreak (the
 * spec's "name, then match score").
 */
internal fun alphabeticalTitleOrder(lowerQuery: String): Comparator<SearchTitleResult> {
    val names = java.util.IdentityHashMap<SearchTitleResult, String>()
    val scores = java.util.IdentityHashMap<SearchTitleResult, Int>()
    val collator = java.text.Collator.getInstance().apply {
        strength = java.text.Collator.PRIMARY
    }
    return Comparator { a, b ->
        val byName = collator.compare(
            names.getOrPut(a) { a.name.trim() },
            names.getOrPut(b) { b.name.trim() }
        )
        if (byName != 0) {
            byName
        } else {
            scores.getOrPut(b) { searchMatchScore(lowerQuery, b.name) }
                .compareTo(scores.getOrPut(a) { searchMatchScore(lowerQuery, a.name) })
        }
    }
}

/** Parsed free-text query: year and media type become filters, not words. */
internal data class ParsedSearchQuery(
    val text: String,
    val year: Int? = null,
    val type: TitleTypeFilter? = null
)

internal fun parseSearchQuery(raw: String): ParsedSearchQuery {
    val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
    if (tokens.size <= 1) return ParsedSearchQuery(raw.trim())
    var year: Int? = null
    var type: TitleTypeFilter? = null
    while (tokens.size > 1) {
        val last = tokens.last().lowercase(java.util.Locale.ROOT)
        val parsedYear = last.toIntOrNull()
        when {
            year == null && parsedYear != null && parsedYear in 1900..2099 -> {
                year = parsedYear
                tokens.removeAt(tokens.lastIndex)
            }
            type == null && last in setOf("movie", "movies", "film", "films") -> {
                type = TitleTypeFilter.MOVIES
                tokens.removeAt(tokens.lastIndex)
            }
            type == null && last in setOf("series", "show", "shows", "tv") -> {
                type = TitleTypeFilter.SERIES
                tokens.removeAt(tokens.lastIndex)
            }
            else -> break
        }
    }
    return ParsedSearchQuery(tokens.joinToString(" "), year, type)
}

/** Accent-folded, lowercased name so es/de accented titles sort with their letter. */
internal fun foldSearchName(name: String): String {
    val normalized = java.text.Normalizer.normalize(name.trim(), java.text.Normalizer.Form.NFD)
    return normalized.replace(Regex("[\\u0300-\\u036f]+"), "").lowercase(java.util.Locale.ROOT)
}

/**
 * The Titles chip of the hero's count line, said in the terms of the current
 * filter: "Showing 24 of 148 titles" for the whole rail, "12 movies" when the
 * viewer narrowed to films.
 *
 * Only the ALL wording can quote the total: [total] is TMDB's count of BOTH
 * waves together, so "of 148" beside a movie count would be comparing a
 * filtered list with an unfiltered total.
 */
internal fun titleCountLabel(
    count: Int,
    filter: TitleTypeFilter,
    total: Int
): String = when (filter) {
    TitleTypeFilter.MOVIES -> if (count == 1) "1 movie" else "$count movies"
    TitleTypeFilter.SERIES -> "$count series"
    TitleTypeFilter.ALL -> when {
        total > count -> "Showing $count of $total titles"
        count == 1 -> "1 title"
        else -> "$count titles"
    }
}

/**
 * What the rail says when the type filter excludes everything that matched -
 * a real answer ("you searched, there are no series") and not the generic
 * "No matches found", which would be saying the search itself found nothing.
 */
internal fun titlesEmptyLabel(filter: TitleTypeFilter): String = when (filter) {
    TitleTypeFilter.MOVIES -> "No movies match."
    TitleTypeFilter.SERIES -> "No series match."
    TitleTypeFilter.ALL -> "No matches found."
}
