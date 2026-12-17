package com.kennyb1201.kbstream.ui.search

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.tvdb.TvdbSearchHit

/**
 * Positive-evidence dedupe set for merging remote TVDB search hits into the
 * Titles rail (spec 2026-12-16, F2). Existing TMDB/F12 cards win; TVDB only
 * fills gaps.
 */
internal data class TvdbDedupeEvidence(
    val ids: Set<String> = emptySet(),
    val nameYears: Set<String> = emptySet(),
    val imdbKeys: Set<String> = emptySet()
)

/** Builds the dedupe evidence from the cards already on the rail plus learned keys. */
internal fun buildTvdbDedupeEvidence(
    existing: List<SearchTitleResult>,
    learned: TmdbDedupIndex = TmdbDedupIndex(),
    resolvedIds: Map<String, String> = emptyMap()
): TvdbDedupeEvidence {
    val ids = HashSet<String>(learned.ids)
    val nameYears = HashSet<String>(learned.nameYears)
    val imdbKeys = HashSet<String>()
    existing.forEach { card ->
        ids += TmdbDedupIndex.idKey(card.type, card.id)
        TmdbDedupIndex.nameYearKey(card.type, card.name, card.year)?.let { nameYears += it }
        val normalizedType = card.type.trim().lowercase()
        val rawId = card.id.removePrefix("tmdb:")
        val imdb = resolvedIds["$normalizedType::$rawId"]?.trim()
        if (!imdb.isNullOrEmpty()) {
            imdbKeys += "$normalizedType::$imdb"
            ids += TmdbDedupIndex.idKey(card.type, imdb)
        }
    }
    return TvdbDedupeEvidence(ids = ids, nameYears = nameYears, imdbKeys = imdbKeys)
}

/** True only on positive evidence (same type:id, known IMDb, or name/alias + year). */
internal fun tvdbHitIsDuplicate(
    hit: TvdbSearchHit,
    tmdbId: Int?,
    evidence: TvdbDedupeEvidence
): Boolean {
    val normalizedType = hit.type.trim().lowercase()
    if (tmdbId != null && tmdbId > 0 &&
        TmdbDedupIndex.idKey(hit.type, "tmdb:$tmdbId") in evidence.ids
    ) {
        return true
    }
    if (TmdbDedupIndex.idKey(hit.type, "tvdb:${hit.tvdbId}") in evidence.ids) return true
    val imdb = hit.imdbId?.trim()
    if (!imdb.isNullOrEmpty()) {
        if ("$normalizedType::$imdb" in evidence.imdbKeys) return true
        if (TmdbDedupIndex.idKey(hit.type, imdb) in evidence.ids) return true
    }
    val year = hit.year ?: return false
    val canonicalKey = TmdbDedupIndex.nameYearKey(hit.type, hit.name, year)
    if (canonicalKey != null && canonicalKey in evidence.nameYears) return true
    return hit.aliases.any { alias ->
        val aliasKey = TmdbDedupIndex.nameYearKey(hit.type, alias, year)
        aliasKey != null && aliasKey in evidence.nameYears
    }
}

/** Records the ids and alias name+year keys a duplicate hit teaches the index. */
internal fun TvdbDedupeEvidence.learningDuplicate(
    hit: TvdbSearchHit,
    tmdbId: Int?
): TvdbDedupeEvidence {
    val newIds = HashSet(ids)
    val newImdb = HashSet(imdbKeys)
    if (tmdbId != null && tmdbId > 0) {
        newIds += TmdbDedupIndex.idKey(hit.type, "tmdb:$tmdbId")
    }
    newIds += TmdbDedupIndex.idKey(hit.type, "tvdb:${hit.tvdbId}")
    hit.imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { imdb ->
        newIds += TmdbDedupIndex.idKey(hit.type, imdb)
        newImdb += "${hit.type.trim().lowercase()}::$imdb"
    }
    val newNameYears = HashSet(nameYears)
    hit.year?.let { year ->
        (listOf(hit.name) + hit.aliases).forEach { name ->
            TmdbDedupIndex.nameYearKey(hit.type, name, year)?.let { newNameYears += it }
        }
    }
    return TvdbDedupeEvidence(newIds, newNameYears, newImdb)
}

/** Records the keys an added TVDB-only card contributes to add-on dedupe. */
internal fun TvdbDedupeEvidence.learningAddedCard(
    card: SearchTitleResult,
    hit: TvdbSearchHit
): TvdbDedupeEvidence {
    val newIds = HashSet(ids)
    val newImdb = HashSet(imdbKeys)
    newIds += TmdbDedupIndex.idKey(card.type, card.id)
    newIds += TmdbDedupIndex.idKey(card.type, "tvdb:${hit.tvdbId}")
    hit.imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { imdb ->
        newIds += TmdbDedupIndex.idKey(card.type, imdb)
        newImdb += "${card.type.trim().lowercase()}::$imdb"
    }
    val newNameYears = HashSet(nameYears)
    card.year?.let { year ->
        (listOf(card.name) + hit.aliases).forEach { name ->
            TmdbDedupIndex.nameYearKey(card.type, name, year)?.let { newNameYears += it }
        }
    }
    return TvdbDedupeEvidence(newIds, newNameYears, newImdb)
}

/** Match band over a TVDB hit's canonical name AND all aliases. */
internal fun tvdbHitMatchBand(query: String, hit: TvdbSearchHit): Int {
    val lower = query.trim().lowercase()
    val canonical = searchMatchScore(lower, hit.name)
    val aliasBest = hit.aliases.maxOfOrNull { searchMatchScore(lower, it) } ?: 0
    return maxOf(canonical, aliasBest)
}

/**
 * Builds one TVDB-only card. [late] cards carry a -1 band so BEST_MATCH keeps
 * them at the tail (invariant 4); pre-publish cards carry their alias band so
 * they slot after TMDB cards of the same band.
 */
internal fun tvdbSearchCard(
    query: String,
    hit: TvdbSearchHit,
    tmdbId: Int,
    order: Int = 0,
    late: Boolean = false
): SearchTitleResult {
    val id = "tmdb:$tmdbId"
    val band = if (late) -1 else tvdbHitMatchBand(query, hit)
    return SearchTitleResult(
        id = id,
        type = hit.type,
        name = hit.name,
        poster = hit.posterUrl,
        year = hit.year,
        rating = null,
        meta = MetaPreview(
            id = id,
            type = hit.type,
            name = hit.name,
            poster = hit.posterUrl
        ),
        source = SearchTitleSource.TVDB_SEARCH,
        matchBand = band,
        sourceOrder = order
    )
}

/**
 * Pre-publish rank (spec 2026-12-16, F2): TMDB relative order is byte-identical;
 * each TVDB band lands after TMDB cards of the same band and before the next
 * lower band. Within one TVDB band, response order (sourceOrder) is kept.
 */
internal fun mergeTvdbCardsRanked(
    tmdbItems: List<SearchTitleResult>,
    tvdbCards: List<SearchTitleResult>,
    lowerQuery: String
): List<SearchTitleResult> {
    if (tvdbCards.isEmpty()) return tmdbItems
    val tmdbBands = tmdbItems.map { it.matchBand ?: searchMatchScore(lowerQuery, it.name) }
    val tvdbBands = tvdbCards.map { it.matchBand ?: searchMatchScore(lowerQuery, it.name) }
    if (tmdbItems.isEmpty()) {
        return tvdbCards
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<SearchTitleResult>> { tvdbBands[it.index] }
                    .thenBy { it.value.sourceOrder }
            )
            .map { it.value }
    }
    val bands = (tmdbBands + tvdbBands).distinct().sortedDescending()
    val out = ArrayList<SearchTitleResult>(tmdbItems.size + tvdbCards.size)
    bands.forEach { band ->
        tmdbItems.forEachIndexed { index, item ->
            if (tmdbBands[index] == band) out += item
        }
        tvdbCards
            .withIndex()
            .filter { (index, _) -> tvdbBands[index] == band }
            .sortedBy { it.value.sourceOrder }
            .forEach { out += it.value }
    }
    return out
}
