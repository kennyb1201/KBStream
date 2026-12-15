package com.kennyb1201.kbstream.data.tvdb

/**
 * The pure rules of TVDB episode gap-fill (spec 2026-12-14, F2).
 *
 * TMDB stays the primary source: every field it already has is kept untouched,
 * and TVDB only fills what is blank, null or non-positive. The rules are pure
 * so a JVM test can pin every "TMDB wins where present" case without a device.
 */

/** The TVDB fields that may fill a TMDB episode gap (spec 2026-12-14, F2). */
internal data class TvdbEpisodeFill(
    val name: String? = null,
    val overview: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val image: String? = null
) {
    val isEmpty: Boolean
        get() = name == null && overview == null && airDate == null &&
            runtimeMinutes == null && image == null
}

/** The one TVDB record that stands for a TMDB episode, and why it was matched. */
internal data class TvdbEpisodeMatch(
    val tmdbSeason: Int,
    val tmdbEpisode: Int,
    val tvdb: TvdbEpisodeRecord
)

/**
 * Joins TVDB records to TMDB episodes for one listed season (spec 2026-12-14, F2).
 *
 * Order of proof:
 *  1. A chosen alternate order's catalogue maps its order numbers to TMDB
 *     identities, so the order the viewer picked decides which TVDB record is
 *     the same episode (chosen alternate order numbering respected).
 *  2. Otherwise (or for rows the catalogue could not join) the default order's
 *     season and episode number match directly.
 *  3. A last exact-air-date match for a row whose date both sources agree on.
 *
 * First match wins, and one TVDB record is used once, so a duplicate date can
 * never fan one record out to two episodes.
 */
internal fun matchTvdbEpisodes(
    tvdb: List<TvdbEpisodeRecord>,
    season: Int,
    catalogue: TvdbCatalogue?,
    tmdbEpisodes: List<TvdbTmdbEpisode>
): List<TvdbEpisodeMatch> {
    if (tvdb.isEmpty() || tmdbEpisodes.isEmpty()) return emptyList()
    val out = ArrayList<TvdbEpisodeMatch>()
    val used = BooleanArray(tvdb.size)

    fun recordFor(seasonNumber: Int, number: Int): Int =
        tvdb.indices.firstOrNull { index ->
            !used[index] &&
                tvdb[index].season == seasonNumber &&
                tvdb[index].number == number
        } ?: -1

    fun dateOfTvdb(value: String?): String? =
        value?.trim()?.takeIf { it.length >= 10 }?.take(10)

    fun dateOfTmdb(value: String?): String? =
        value?.trim()?.takeIf { it.length >= 10 }?.take(10)

    // 1. The chosen alternate order's mapping.
    if (catalogue != null && catalogue.seasonType.isNotBlank()) {
        val byOrder = catalogue.episodes
            .filter { it.tmdbSeason == season && it.tmdbEpisode != null }
            .associateBy { it.tmdbEpisode!! }
        tmdbEpisodes.forEach { tmdb ->
            if (tmdb.season != season) return@forEach
            val mapped = byOrder[tmdb.episode] ?: return@forEach
            val index = recordFor(mapped.orderSeason, mapped.orderEpisode)
            if (index >= 0) {
                used[index] = true
                out += TvdbEpisodeMatch(season, tmdb.episode, tvdb[index])
            }
        }
    }

    // 2. Default-order season and episode number.
    val matched = out.map { it.tmdbEpisode }.toMutableSet()
    tmdbEpisodes.forEach { tmdb ->
        if (tmdb.season != season || tmdb.episode in matched) return@forEach
        val index = recordFor(season, tmdb.episode)
        if (index >= 0) {
            used[index] = true
            matched += tmdb.episode
            out += TvdbEpisodeMatch(season, tmdb.episode, tvdb[index])
        }
    }

    // 3. Exact air date for anything still unmatched.
    tmdbEpisodes.forEach { tmdb ->
        if (tmdb.season != season || tmdb.episode in matched) return@forEach
        val date = dateOfTmdb(tmdb.airDate) ?: return@forEach
        val index = tvdb.indices.firstOrNull { candidate ->
            !used[candidate] && dateOfTvdb(tvdb[candidate].airDate) == date
        } ?: return@forEach
        used[index] = true
        matched += tmdb.episode
        out += TvdbEpisodeMatch(season, tmdb.episode, tvdb[index])
    }

    return out
}

/** The fillable fields of one TVDB record; blank values are never a fill. */
internal fun tvdbEpisodeFill(record: TvdbEpisodeRecord): TvdbEpisodeFill =
    TvdbEpisodeFill(
        name = record.name?.trim()?.takeIf { it.isNotEmpty() },
        overview = record.overview?.trim()?.takeIf { it.isNotEmpty() },
        airDate = record.airDate?.trim()?.takeIf { it.isNotEmpty() },
        runtimeMinutes = record.runtimeMinutes?.takeIf { it > 0 },
        image = record.image?.trim()?.takeIf { it.isNotEmpty() }
    )

/**
 * What TVDB may fill for one episode, given what TMDB already has.
 *
 * A non-blank TMDB name/overview/date/image and a positive TMDB runtime are
 * never replaced (spec 2026-12-14, F2: "TMDB wins where present; TVDB never
 * overwrites non-empty TMDB data"). Returns null when nothing is missing.
 */
internal fun tvdbGapFill(
    tmdbName: String?,
    tmdbOverview: String?,
    tmdbAirDate: String?,
    tmdbRuntimeMinutes: Int?,
    tmdbImage: String?,
    fill: TvdbEpisodeFill?
): TvdbEpisodeFill? {
    if (fill == null || fill.isEmpty) return null
    val name = if (tmdbName.isNullOrBlank()) fill.name else null
    val overview = if (tmdbOverview.isNullOrBlank()) fill.overview else null
    val airDate = if (tmdbAirDate.isNullOrBlank()) fill.airDate else null
    val runtime = if (tmdbRuntimeMinutes == null || tmdbRuntimeMinutes <= 0) {
        fill.runtimeMinutes
    } else {
        null
    }
    val image = if (tmdbImage.isNullOrBlank()) fill.image else null
    val out = TvdbEpisodeFill(name, overview, airDate, runtime, image)
    return out.takeIf { !it.isEmpty }
}

/** The TVDB specials (season 0), in episode order. */
internal fun tvdbSpecials(records: List<TvdbEpisodeRecord>): List<TvdbEpisodeRecord> =
    records.filter { it.season == 0 && it.number > 0 }.sortedBy { it.number }

/** True when TVDB carries at least one special for this show. */
internal fun hasTvdbSpecials(records: List<TvdbEpisodeRecord>): Boolean =
    records.any { it.season == 0 && it.number > 0 }
