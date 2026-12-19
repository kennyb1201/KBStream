package com.kennyb1201.kbstream.data.tmdb

import java.util.Locale

/**
 * One genre chip Detail paints. A positive [id] is a real TMDB genre and can
 * open its Tag page; id <= 0 is an honest unresolved label (dimmer, not a
 * navigation target) - never a bogus negative TVDB id.
 */
data class DetailGenreTag(
    val id: Int,
    val name: String
) {
    val navigable: Boolean get() = id > 0

    /** Stable key: positive id when known, normalized name otherwise. */
    val key: String
        get() = if (id > 0) {
            "genre:$id"
        } else {
            "genre:unresolved:${DetailGenreResolver.normalizeName(name)}"
        }
}

data class DetailGenreInputs(
    val names: List<String>,
    val source: String
)

data class DetailGenreResolution(
    val tags: List<DetailGenreTag>,
    val source: String
)

/**
 * Resolves genre display names to the cached TMDB genre union (spec
 * 2026-12-18, Detail tags Batch B). Exact normalized match only; no fuzzy
 * matching, so a wrong id can never open a different genre's Tag page.
 */
object DetailGenreResolver {

    fun normalizeName(name: String): String =
        name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    /** Positive TMDB genres are already real ids; keep their order. */
    fun positiveTags(detailGenres: List<TmdbGenre>): List<DetailGenreTag>? {
        val positive = detailGenres
            .filter { it.id > 0 && it.name.isNotBlank() }
            .distinctBy { it.id }
        return positive.takeIf { it.isNotEmpty() }
            ?.map { DetailGenreTag(it.id, it.name.trim()) }
    }

    /**
     * Which names need resolving and where they came from:
     * TMDB (non-positive placeholders), TVDB gap-fill or the merged meta.
     */
    fun inputs(
        detailGenres: List<TmdbGenre>,
        metaGenres: List<String>
    ): DetailGenreInputs {
        val raw = detailGenres.filter { it.name.isNotBlank() }
        if (raw.isNotEmpty()) {
            val source = if (raw.any { it.id < 0 }) "tvdb" else "meta"
            return DetailGenreInputs(raw.map { it.name }, source)
        }
        val meta = metaGenres.filter { it.isNotBlank() }
        return DetailGenreInputs(meta, if (meta.isNotEmpty()) "meta" else "none")
    }

    /** Resolve names against [vocabulary], deduping case-insensitively. */
    fun resolveNames(
        names: List<String>,
        vocabulary: List<TmdbGenre>
    ): List<DetailGenreTag> {
        val byName = HashMap<String, Int>()
        vocabulary.forEach { genre ->
            if (genre.id > 0 && genre.name.isNotBlank()) {
                byName.putIfAbsent(normalizeName(genre.name), genre.id)
            }
        }
        val seen = HashSet<String>()
        val tags = ArrayList<DetailGenreTag>()
        names.forEach { raw ->
            val display = raw.trim().replace(Regex("\\s+"), " ")
            if (display.isEmpty()) return@forEach
            val normalized = normalizeName(display)
            if (!seen.add(normalized)) return@forEach
            tags += DetailGenreTag(byName[normalized] ?: 0, display)
        }
        return tags
    }

    /** Pure end-to-end resolver used by tests and the repository. */
    fun resolve(
        detailGenres: List<TmdbGenre>,
        metaGenres: List<String>,
        vocabulary: List<TmdbGenre>
    ): DetailGenreResolution {
        positiveTags(detailGenres)?.let { tags ->
            return DetailGenreResolution(tags, "tmdb")
        }
        val input = inputs(detailGenres, metaGenres)
        if (input.names.isEmpty()) return DetailGenreResolution(emptyList(), "none")
        return DetailGenreResolution(resolveNames(input.names, vocabulary), input.source)
    }

    /**
     * Immediate paint shape before any vocabulary fetch: positive TMDB ids
     * stay clickable, name-only inputs paint as honest unresolved chips, and
     * empty inputs paint nothing.
     */
    fun immediateResolution(
        detailGenres: List<TmdbGenre>,
        metaGenres: List<String>
    ): DetailGenreResolution {
        positiveTags(detailGenres)?.let { tags ->
            return DetailGenreResolution(tags, "tmdb")
        }
        val input = inputs(detailGenres, metaGenres)
        if (input.names.isEmpty()) return DetailGenreResolution(emptyList(), "none")
        return DetailGenreResolution(resolveNames(input.names, emptyList()), input.source)
    }

    private fun sourceRank(source: String): Int = when (source) {
        "tmdb" -> 2
        "meta", "tvdb" -> 1
        else -> 0
    }

    /**
     * Monotonic publish guard for the repeated refreshes in one Detail open.
     * A later resolution may upgrade unresolved chips to navigable ones, add
     * navigable chips, or upgrade the source; it may never shrink the row,
     * replace a navigable chip with an unresolved one, or downgrade the source.
     * Null means the new candidate is no improvement and the paint stays.
     */
    fun monotonicPublish(
        currentTags: List<DetailGenreTag>,
        currentSource: String,
        candidate: DetailGenreResolution
    ): DetailGenreResolution? {
        if (candidate.tags.isEmpty()) return null
        if (currentTags.isEmpty()) return candidate
        val currentRank = sourceRank(currentSource)
        val candidateRank = sourceRank(candidate.source)
        if (candidateRank < currentRank) return null

        val currentNavigable = currentTags.filter { it.navigable }
        val candidateByName = candidate.tags.associateBy { normalizeName(it.name) }
        val preservesNavigable = currentNavigable.all { existing ->
            candidateByName[normalizeName(existing.name)]?.navigable == true
        }
        if (preservesNavigable &&
            candidate.tags.size >= currentTags.size &&
            candidate.tags.count { it.navigable } >= currentNavigable.size
        ) {
            return DetailGenreResolution(candidate.tags, candidate.source)
        }

        val merged = currentTags.toMutableList()
        var changed = false
        candidate.tags.forEach { incoming ->
            val index = merged.indexOfFirst {
                normalizeName(it.name) == normalizeName(incoming.name)
            }
            if (index >= 0) {
                if (incoming.navigable && !merged[index].navigable) {
                    merged[index] = incoming
                    changed = true
                }
            } else if (incoming.navigable) {
                merged += incoming
                changed = true
            }
        }
        val upgradedSource = if (candidateRank > currentRank) candidate.source else currentSource
        if (!changed) {
            return when {
                upgradedSource != currentSource ->
                    DetailGenreResolution(currentTags, upgradedSource)
                candidate.tags.size < currentTags.size && preservesNavigable ->
                    DetailGenreResolution(currentTags, currentSource)
                else -> null
            }
        }
        return DetailGenreResolution(merged, upgradedSource)
    }
}
