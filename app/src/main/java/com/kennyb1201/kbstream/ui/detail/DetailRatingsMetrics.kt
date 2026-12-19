package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.reporting.DetailRatingsDiagnostics
import com.kennyb1201.kbstream.data.reporting.DetailRatingsSnapshot
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import java.time.LocalDate

/**
 * Records the one bounded `detail.ratings:` diagnostics line for the grid.
 * Called on tab entry and source/count changes, never on focus moves.
 */
internal fun recordDetailRatingsDiagnostics(
    detailKey: String,
    columns: List<RatingSeasonColumn>,
    source: RatingsSource,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    today: LocalDate
) {
    val (cells, scored) = ratingsGridCounts(
        columns = columns,
        source = source,
        imdbRatings = imdbRatings,
        malRatings = malRatings,
        episodesBySeason = episodesBySeason,
        today = today
    )
    val remembered = DetailRatingsMemory.read(detailKey)?.takeIf { state ->
        columns.getOrNull(state.seasonIndex)?.let { column ->
            state.episode in 1..column.episodeCount
        } == true
    }
    val focus = remembered
        ?: initialRatingsGridFocus(columns, source, imdbRatings, malRatings, today)
    val column = focus?.let { columns.getOrNull(it.seasonIndex) }
    DetailRatingsDiagnostics.record(
        DetailRatingsSnapshot(
            source = source.name.lowercase(),
            seasons = columns.size,
            cells = cells,
            scored = scored,
            focusedSeason = column?.seasonNumber ?: -1,
            focusedEpisode = focus?.episode ?: -1
        )
    )
}
