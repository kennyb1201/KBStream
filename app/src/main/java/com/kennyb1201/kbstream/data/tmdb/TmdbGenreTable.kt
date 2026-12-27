package com.kennyb1201.kbstream.data.tmdb

import java.util.Locale

/**
 * One canonical cross-media genre (Drilldowns Batch B).
 *
 * TMDB's movie and TV genre lists are separate id spaces. A genre that exists
 * in both usually shares its id, but a few have different ids and spellings on
 * TV, and several movie genres have no TV counterpart at all. This table is the
 * one definition of that relationship: every drilldown discover call maps the
 * selected canonical genre id through [genreIdForMedia] to the id valid for
 * the media type it is querying. A null counterpart drops that media type's
 * rail instead of querying a wrong id into emptiness.
 *
 * Canonical identity is the movie id where a movie genre exists (the original
 * Browse ids), else the TV id for TV-only genres. Identity never comes from a
 * displayed English label.
 */
internal data class CrossMediaGenre(
    val canonicalId: Int,
    val key: String,
    val movieId: Int?,
    val tvId: Int?,
    val movieName: String?,
    val tvName: String?
) {
    /** Canonical display name for chip lists (movie spelling where it exists). */
    val name: String get() = movieName ?: tvName ?: key

    fun idFor(isTv: Boolean): Int? = if (isTv) tvId else movieId

    fun nameFor(isTv: Boolean): String? = if (isTv) tvName else movieName
}

/**
 * The complete table. TV-only genres carry a null movie id; movie-only genres
 * (Horror, History, Music, Romance, Thriller, TV Movie) carry a null TV id.
 *
 * Science Fiction precedes Fantasy on purpose: both pair with TV 10765, and
 * when a raw TV id 10765 arrives from Detail it canonicalizes to the Sci-Fi
 * side (878), the same way raw TV 10759 resolves to Action (28) and 10768 to
 * War (10752).
 */
internal val CROSS_MEDIA_GENRES: List<CrossMediaGenre> = listOf(
    CrossMediaGenre(28, "action", 28, 10759, "Action", "Action & Adventure"),
    CrossMediaGenre(12, "adventure", 12, 10759, "Adventure", "Action & Adventure"),
    CrossMediaGenre(16, "animation", 16, 16, "Animation", "Animation"),
    CrossMediaGenre(35, "comedy", 35, 35, "Comedy", "Comedy"),
    CrossMediaGenre(80, "crime", 80, 80, "Crime", "Crime"),
    CrossMediaGenre(99, "documentary", 99, 99, "Documentary", "Documentary"),
    CrossMediaGenre(18, "drama", 18, 18, "Drama", "Drama"),
    CrossMediaGenre(10751, "family", 10751, 10751, "Family", "Family"),
    CrossMediaGenre(878, "science-fiction", 878, 10765, "Science Fiction", "Sci-Fi & Fantasy"),
    CrossMediaGenre(14, "fantasy", 14, 10765, "Fantasy", "Sci-Fi & Fantasy"),
    CrossMediaGenre(36, "history", 36, null, "History", null),
    CrossMediaGenre(27, "horror", 27, null, "Horror", null),
    CrossMediaGenre(10402, "music", 10402, null, "Music", null),
    CrossMediaGenre(9648, "mystery", 9648, 9648, "Mystery", "Mystery"),
    CrossMediaGenre(10749, "romance", 10749, null, "Romance", null),
    CrossMediaGenre(10770, "tv-movie", 10770, null, "TV Movie", null),
    CrossMediaGenre(53, "thriller", 53, null, "Thriller", null),
    CrossMediaGenre(10752, "war", 10752, 10768, "War", "War & Politics"),
    CrossMediaGenre(37, "western", 37, 37, "Western", "Western"),
    CrossMediaGenre(10762, "kids", null, 10762, null, "Kids"),
    CrossMediaGenre(10763, "news", null, 10763, null, "News"),
    CrossMediaGenre(10764, "reality", null, 10764, null, "Reality"),
    CrossMediaGenre(10766, "soap", null, 10766, null, "Soap"),
    CrossMediaGenre(10767, "talk", null, 10767, null, "Talk")
)

/**
 * Raw movie or TV id -> canonical entry. Canonical ids and movie ids are
 * registered first; the shared TV ids that map to two movie genres keep the
 * first entry (Action for 10759, Science Fiction for 10765).
 */
private val crossMediaByRawId: Map<Int, CrossMediaGenre> = buildMap {
    CROSS_MEDIA_GENRES.forEach { put(it.canonicalId, it) }
    CROSS_MEDIA_GENRES.forEach { entry -> entry.movieId?.let { put(it, entry) } }
    CROSS_MEDIA_GENRES.forEach { entry ->
        val tvId = entry.tvId ?: return@forEach
        if (tvId !in this) put(tvId, entry)
    }
}

private fun normalizeGenreName(name: String): String =
    name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

private val crossMediaByName: Map<String, CrossMediaGenre> by lazy {
    val byName = HashMap<String, CrossMediaGenre>()
    CROSS_MEDIA_GENRES.forEach { entry ->
        listOfNotNull(entry.movieName, entry.tvName).forEach { name ->
            val key = normalizeGenreName(name)
            if (key !in byName) byName[key] = entry
        }
    }
    byName
}

/** The table entry for a canonical id, either spelling, or a raw TV id. */
internal fun canonicalGenreEntry(genreId: Int): CrossMediaGenre? =
    crossMediaByRawId[genreId]

/** Canonical identity for any genre id from either TMDB id space. */
internal fun canonicalGenreId(genreId: Int): Int =
    canonicalGenreEntry(genreId)?.canonicalId ?: genreId

/**
 * The id to send to /discover for [genreId] in the movie or TV namespace.
 * Null means the genre has no counterpart in that media type: the caller drops
 * that media type's rail honestly. Unknown ids pass through unchanged.
 */
internal fun genreIdForMedia(genreId: Int, isTv: Boolean): Int? {
    val entry = canonicalGenreEntry(genreId)
    val mapped = entry?.idFor(isTv) ?: if (entry == null) genreId else null
    com.kennyb1201.kbstream.data.reporting.DrilldownsTrace.noteGenreId(
        canonicalGenreId(genreId),
        isTv,
        mapped
    )
    return mapped
}

/** The /discover id for a rail title's media type ("MOVIES · ..."/"SERIES · ..."). */
internal fun genreRailMediaId(genreId: Int, railTitle: String): Int? {
    val isTv = when (railTitle.substringBefore("\u00B7").trim().uppercase(Locale.ROOT)) {
        "MOVIES" -> false
        "SERIES" -> true
        else -> return null
    }
    return genreIdForMedia(genreId, isTv)
}

/**
 * The comma-joined with_genres value for a cross-genre rail, mapped to the
 * media type being queried. Null means this media type has no counterpart for
 * the selected genre (or for a genre base), so that rail is dropped honestly.
 */
internal fun crossGenreWithGenres(
    base: CrossBase,
    genreId: Int,
    isTv: Boolean
): String? {
    val mapped = genreIdForMedia(genreId, isTv) ?: return null
    if (base.kind == "genre") {
        val baseId = genreIdForMedia(base.id, isTv) ?: return null
        return if (baseId == mapped) baseId.toString() else "$baseId,$mapped"
    }
    return mapped.toString()
}

/** The /discover id for a lower-cased English genre name (Search picker). */
internal fun genreIdForName(name: String, isTv: Boolean): Int? =
    crossMediaByName[normalizeGenreName(name)]?.idFor(isTv)

/**
 * Merge TMDB's movie and TV genre lists into one canonical chip list: the TV
 * spellings of paired genres collapse onto their canonical entry, TV-only
 * genres stay, and no chip carries a duplicate canonical id. Movie labels win
 * when both lists are present; localized lists take the same path.
 */
internal fun mergeBrowseGenres(
    movieGenres: List<TmdbGenre>,
    tvGenres: List<TmdbGenre>
): List<TmdbGenre> {
    val merged = LinkedHashMap<Int, TmdbGenre>()
    fun addAll(genres: List<TmdbGenre>) {
        genres.forEach { genre ->
            val entry = canonicalGenreEntry(genre.id)
            val canonicalId = entry?.canonicalId ?: genre.id
            if (canonicalId !in merged) {
                val name = genre.name.trim().ifEmpty { entry?.name ?: genre.name }
                merged[canonicalId] = TmdbGenre(canonicalId, name)
            }
        }
    }
    addAll(movieGenres)
    addAll(tvGenres)
    return merged.values.sortedBy { it.name }
}

/**
 * Vocabulary for Detail's name fallback: canonical chips plus both TMDB
 * spellings of their paired genres, all pointing at the canonical id, so a
 * legacy meta name like "Action & Adventure" still resolves to one genre.
 */
internal fun canonicalGenreVocabulary(genres: List<TmdbGenre>): List<TmdbGenre> {
    val result = LinkedHashMap<String, TmdbGenre>()
    fun add(genre: TmdbGenre) {
        val key = normalizeGenreName(genre.name)
        if (genre.id > 0 && key.isNotEmpty() && key !in result) {
            result[key] = genre
        }
    }
    genres.forEach { genre ->
        add(genre)
        val entry = canonicalGenreEntry(genre.id) ?: return@forEach
        listOfNotNull(entry.movieName, entry.tvName).forEach { alias ->
            add(TmdbGenre(entry.canonicalId, alias))
        }
    }
    return result.values.toList()
}
