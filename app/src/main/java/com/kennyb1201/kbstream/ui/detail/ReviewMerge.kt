package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.tmdb.TmdbReview

/**
 * The review rail's merge rule (spec 2026-11-22 F1; extended by D1/D5).
 *
 * The two sources publish independently and must not depend on which answered
 * first. The merge now also:
 *
 *  - drops blank review bodies;
 *  - de-dupes by id AND by the same normalized text (cross-posted TMDB/Trakt
 *    paints once, with both attributions);
 *  - interleaves by date across sources, own review pinned first;
 *  - offers newest / oldest / helpful ordering (helpful where source offers it).
 */
enum class ReviewSort { NEWEST, OLDEST, HELPFUL }

internal data class ReviewRailCard(
    val review: TmdbReview,
    val sources: List<String>
)

internal object ReviewRailRules {

    private val whitespace = Regex("\\s+")

    fun normalizeText(text: String): String =
        text.trim().lowercase().replace(whitespace, " ")

    fun sourcesOf(review: TmdbReview): List<String> {
        if (review.sources.isNotEmpty()) return review.sources.distinct()
        if (review.id.startsWith("trakt:")) return listOf("Trakt")
        return listOf("TMDB")
    }

    fun createdAtMs(review: TmdbReview): Long? {
        val raw = review.createdAt?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching {
                java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
            }.getOrNull()
            ?: runCatching {
                java.time.LocalDate.parse(raw.take(10))
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
    }

    private fun mergeSources(a: List<String>, b: List<String>): List<String> =
        (a + b).distinct()

    /**
     * Merge TMDB + Trakt into the rail's canonical list:
     * blank-free, id/text de-duped, own pinned first, interleaved by date.
     */
    fun mergeReviews(
        tmdb: List<TmdbReview>,
        trakt: List<TmdbReview>,
        sort: ReviewSort = ReviewSort.NEWEST
    ): List<TmdbReview> {
        val combined = ArrayList<TmdbReview>(tmdb.size + trakt.size)
        val byId = HashMap<String, Int>()
        val byText = HashMap<String, Int>()

        fun add(review: TmdbReview, source: String) {
            if (review.content.isBlank()) return
            val normalized = normalizeText(review.content)
            val existingIndex = byId[review.id] ?: byText[normalized]
            if (existingIndex != null) {
                val existing = combined[existingIndex]
                combined[existingIndex] = existing.copy(
                    sources = mergeSources(sourcesOf(existing), sourcesOf(review) + source),
                    own = existing.own || review.own,
                    likes = maxOf(existing.likes, review.likes),
                    replies = maxOf(existing.replies, review.replies)
                )
                byId[review.id] = existingIndex
                byText[normalized] = existingIndex
                return
            }
            val merged = review.copy(sources = (sourcesOf(review) + source).distinct())
            val index = combined.size
            combined += merged
            byId[review.id] = index
            byText[normalized] = index
        }

        tmdb.forEach { add(it, "TMDB") }
        trakt.forEach { add(it, "Trakt") }
        return order(combined, sort)
    }

    fun order(reviews: List<TmdbReview>, sort: ReviewSort): List<TmdbReview> {
        val indexed = reviews.withIndex().map { it.value to it.index }
        val sorted = when (sort) {
            ReviewSort.HELPFUL -> indexed.sortedWith(
                compareByDescending<Pair<TmdbReview, Int>> { it.first.likes }
                    .thenByDescending { createdAtMs(it.first) ?: Long.MIN_VALUE }
                    .thenBy { it.second }
            )
            ReviewSort.OLDEST -> indexed.sortedWith(
                compareBy<Pair<TmdbReview, Int>> { createdAtMs(it.first) ?: Long.MAX_VALUE }
                    .thenBy { it.second }
            )
            ReviewSort.NEWEST -> indexed.sortedWith(
                compareByDescending<Pair<TmdbReview, Int>> { createdAtMs(it.first) ?: Long.MIN_VALUE }
                    .thenBy { it.second }
            )
        }.map { it.first }
        // Own review pinned first, never reordered by the sort control.
        val own = sorted.filter { it.own }
        val rest = sorted.filterNot { it.own }
        return own + rest
    }
}

/**
 * Generic id+metadata merge kept for callers/tests that supply their own model.
 * Date-bearing rows interleave newest-first; rows with no date keep source
 * order (TMDB then Trakt), which preserves the deterministic old contract.
 */
internal fun <T> mergeReviewSources(
    tmdb: List<T>,
    trakt: List<T>,
    id: (T) -> String,
    text: (T) -> String = { "" },
    createdAtMs: (T) -> Long? = { null },
    likes: (T) -> Int = { 0 },
    own: (T) -> Boolean = { false },
    source: (T) -> String = { "" },
    mergeDuplicate: (T, T) -> T = { first, _ -> first }
): List<T> {
    val combined = ArrayList<T>()
    val byId = HashMap<String, Int>()
    val byText = HashMap<String, Int>()
    fun add(item: T, tag: String) {
        val body = text(item)
        if (body.isNotBlank() && body.trim().isEmpty()) return
        val key = body.trim().lowercase().replace(Regex("\\s+"), " ")
        val existingIndex = byId[id(item)] ?: if (key.isNotEmpty()) byText[key] else null
        if (existingIndex != null) {
            combined[existingIndex] = mergeDuplicate(combined[existingIndex], item)
            return
        }
        val idx = combined.size
        combined += item
        byId[id(item)] = idx
        if (key.isNotEmpty()) byText[key] = idx
    }
    tmdb.forEach { add(it, "TMDB") }
    trakt.forEach { add(it, "Trakt") }
    val hasDates = combined.any { createdAtMs(it) != null }
    val ordered = if (hasDates) {
        combined.withIndex().sortedWith(
            compareByDescending<IndexedValue<T>> { createdAtMs(it.value) ?: Long.MIN_VALUE }
                .thenBy { it.index }
        ).map { it.value }
    } else {
        combined
    }
    val ownItems = ordered.filter { own(it) }
    return ownItems + ordered.filterNot { own(it) }
}
