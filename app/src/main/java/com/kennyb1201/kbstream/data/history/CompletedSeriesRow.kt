package com.kennyb1201.kbstream.data.history

/**
 * The projection behind [WatchHistoryDao.getCompletedSeriesRows] (spec
 * 2026-12-16, F7): only the columns Continue Watching / Upcoming read, plus a
 * computed art-presence flag, instead of all 20 entity columns for ~2,595 rows.
 *
 * ORDER BY stays in the DAO exactly as it was (`completedAt DESC, updatedAt
 * DESC`), so callers see the same sequence they did before.
 */
data class CompletedSeriesRow(
    val id: String,
    val parentId: String,
    val type: String,
    val name: String,
    val season: Int?,
    val episode: Int?,
    val completedAt: Long?,
    val updatedAt: Long,
    val poster: String? = null,
    val backdropUrl: String? = null,
    val clearLogo: String? = null,
    val hasArt: Boolean = false
)

/** Conversion for the recent-rows read, which still returns full entities. */
fun WatchHistoryEntity.toCompletedSeriesRow(): CompletedSeriesRow =
    CompletedSeriesRow(
        id = id,
        parentId = parentId,
        type = type,
        name = name,
        season = season,
        episode = episode,
        completedAt = completedAt,
        updatedAt = updatedAt,
        poster = poster,
        backdropUrl = backdropUrl,
        clearLogo = clearLogo,
        hasArt = !poster.isNullOrBlank() || !backdropUrl.isNullOrBlank()
    )
