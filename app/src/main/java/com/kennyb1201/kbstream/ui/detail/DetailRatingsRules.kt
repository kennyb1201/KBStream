package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tmdb.TmdbSeasonSummary
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import java.time.LocalDate
import java.util.Locale

/**
 * The whole-series Ratings heatmap's pure rules.
 *
 * The screen paints a grid of seasons x episodes, but every decision that can
 * be wrong without a key press - the colour step, the source pick, the ragged
 * column shape, the score suppression for unaired episodes, and the 2D focus
 * geometry - lives here so a JVM test can pin it.
 */

/** One step of the five-step semantic colour scale. */
internal enum class RatingHeatStep(
    val backgroundArgb: Long,
    val foregroundArgb: Long
) {
    BRIGHT_GREEN(0xFF34D399, 0xFF052E16),
    GREEN(0xFF22C55E, 0xFF052E16),
    YELLOW(0xFFFACC15, 0xFF1C1917),
    ORANGE(0xFFFB923C, 0xFF1C1917),
    RED(0xFFDC2626, 0xFFFFFFFF)
}

/** One legend row entry: the semantic step and its printed range. */
internal data class RatingHeatLegendEntry(
    val step: RatingHeatStep,
    val range: String
)

/**
 * The legend row under the grid. It is built from the same five steps as
 * [ratingHeatStep] so the words and the colors cannot drift apart.
 */
internal fun ratingHeatLegendEntries(
    locale: Locale = AppLanguage.currentDisplayLocale()
): List<RatingHeatLegendEntry> {
    fun one(value: Double): String = String.format(locale, "%.1f", value)
    return listOf(
        RatingHeatLegendEntry(RatingHeatStep.BRIGHT_GREEN, "${one(9.0)}+"),
        RatingHeatLegendEntry(RatingHeatStep.GREEN, "${one(8.0)}–${one(8.9)}"),
        RatingHeatLegendEntry(RatingHeatStep.YELLOW, "${one(7.0)}–${one(7.9)}"),
        RatingHeatLegendEntry(RatingHeatStep.ORANGE, "${one(6.0)}–${one(6.9)}"),
        RatingHeatLegendEntry(RatingHeatStep.RED, "< ${one(6.0)}")
    )
}

/**
 * The step for a raw score, or null when there is no score.
 *
 * The step uses the RAW value: 8.95 steps as >= 8.0 (GREEN) while its printed
 * one-decimal label is 9.0. Zero and negative values are "no score", never a
 * red cell.
 */
internal fun ratingHeatStep(score: Double?): RatingHeatStep? {
    if (score == null || !score.isFinite() || score <= 0.0) return null
    return when {
        score >= 9.0 -> RatingHeatStep.BRIGHT_GREEN
        score >= 8.0 -> RatingHeatStep.GREEN
        score >= 7.0 -> RatingHeatStep.YELLOW
        score >= 6.0 -> RatingHeatStep.ORANGE
        else -> RatingHeatStep.RED
    }
}

/** G3: one decimal in the app-language number format, never a hardcoded dot. */
internal fun formatRatingScore(
    score: Double,
    locale: Locale = AppLanguage.currentDisplayLocale()
): String = String.format(locale, "%.1f", score)

internal fun ratingCellDisplay(score: Double?): String =
    score?.takeIf { it > 0.0 && it.isFinite() }?.let(::formatRatingScore) ?: "–"

/** The one source the whole grid draws from. Never mixed per cell. */
internal enum class RatingsSource(val label: String) {
    MAL("MAL"),
    IMDB("IMDb")
}

/**
 * Legacy source rule kept for callers that have no episode coverage.
 * The live grid uses the majority-of-aired-episodes overload below (E2).
 */
internal fun ratingsSource(
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>
): RatingsSource =
    if (malRatings.values.any { it.isNotEmpty() }) RatingsSource.MAL else RatingsSource.IMDB

/**
 * E2: MAL is the grid source only when it scores a strict majority of the
 * aired episodes. One stray MAL cell must never flip the whole grid.
 */
internal fun ratingsSource(
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    columns: List<RatingSeasonColumn>,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    today: LocalDate
): RatingsSource {
    var aired = 0
    var malScored = 0
    columns.forEach { column ->
        val episodes = episodesBySeason[column.seasonNumber]
        for (episode in 1..column.episodeCount) {
            val row = episodes?.firstOrNull { it.episodeNumber == episode }
            val airDate = row?.airDate
            if (isRatingCellUnaired(column.airDate, airDate, today)) continue
            if (row != null && row.airDate.isNullOrBlank()) continue
            aired++
            val score = malRatings[column.seasonNumber]?.get(episode)
            if (score != null && score.isFinite() && score > 0.0 && score <= 10.0) {
                malScored++
            }
        }
    }
    return if (aired > 0 && malScored * 2 > aired) RatingsSource.MAL else RatingsSource.IMDB
}

internal fun ratingsMapFor(
    source: RatingsSource,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>
): Map<Int, Map<Int, Double>> =
    if (source == RatingsSource.MAL) malRatings else imdbRatings

/** One column of the grid: a season summary with its episode count. */
internal data class RatingSeasonColumn(
    val seasonNumber: Int,
    val episodeCount: Int,
    val airDate: String?
)

/**
 * Columns are the summaries with episodes, ascending, with S0 first ONLY when
 * the summary exists AND scores for S0 are already in hand. Never fetches to
 * complete S0.
 */
internal fun ratingSeasonColumns(
    summaries: List<TmdbSeasonSummary>,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>? = null,
    includeSpecials: Boolean = false
): List<RatingSeasonColumn> {
    val s0InHand = !imdbRatings[0].isNullOrEmpty() || !malRatings[0].isNullOrEmpty() ||
        includeSpecials || !episodesBySeason?.get(0).isNullOrEmpty()
    return summaries
        .distinctBy { it.seasonNumber }
        .mapNotNull { summary ->
            val count = summary.episodeCount ?: 0
            if (count <= 0) return@mapNotNull null
            if (summary.seasonNumber == 0 && !s0InHand) return@mapNotNull null
            RatingSeasonColumn(
                seasonNumber = summary.seasonNumber,
                episodeCount = count,
                airDate = summary.airDate
            )
        }
        .sortedWith(compareBy({ it.seasonNumber != 0 }, { it.seasonNumber }))
}

internal fun maxRatingEpisodeCount(columns: List<RatingSeasonColumn>): Int =
    columns.maxOfOrNull { it.episodeCount } ?: 0

internal fun parseRatingDate(raw: String?): LocalDate? =
    raw?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** True when the season or the episode is dated after [today]. */
internal fun isRatingCellUnaired(
    seasonAirDate: String?,
    episodeAirDate: String?,
    today: LocalDate
): Boolean {
    val seasonDate = parseRatingDate(seasonAirDate)
    if (seasonDate?.isAfter(today) == true) return true
    val episodeDate = parseRatingDate(episodeAirDate)
    return episodeDate?.isAfter(today) == true
}

/**
 * The score a grid cell shows, or null for neutral.
 *
 * Missing, <= 0 and unaired all answer null. Scores come from the single grid
 * source's map; TMDB votes never enter the grid.
 */
internal fun ratingCellScore(
    column: RatingSeasonColumn,
    episode: Int,
    ratings: Map<Int, Map<Int, Double>>,
    episodeAirDate: String?,
    today: LocalDate,
    placeholder: Boolean = false
): Double? {
    if (episode < 1 || episode > column.episodeCount) return null
    if (placeholder) return null
    if (isRatingCellUnaired(column.airDate, episodeAirDate, today)) return null
    val score = ratings[column.seasonNumber]?.get(episode) ?: return null
    return score.takeIf { it.isFinite() && it > 0.0 }
}

/**
 * E4: a declared cell is a placeholder when the listing says it is undated or
 * unaired, and a future-dated season suppresses its whole column even before a
 * listing arrives. Placeholders never focus, click or paint a score.
 */
internal fun isRatingCellPlaceholder(
    column: RatingSeasonColumn,
    episode: Int,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    today: LocalDate
): Boolean {
    if (episode < 1 || episode > column.episodeCount) return true
    val row = episodesBySeason[column.seasonNumber]
        ?.firstOrNull { it.episodeNumber == episode }
    return isRatingCellPlaceholderRow(column, episode, row, today)
}

/** H2: the same placeholder rule over a pre-indexed season map (no per-cell scan). */
internal fun isRatingCellPlaceholderIndexed(
    column: RatingSeasonColumn,
    episode: Int,
    episodeByNumber: Map<Int, ResolvedEpisode>?,
    today: LocalDate
): Boolean {
    if (episode < 1 || episode > column.episodeCount) return true
    return isRatingCellPlaceholderRow(column, episode, episodeByNumber?.get(episode), today)
}

private fun isRatingCellPlaceholderRow(
    column: RatingSeasonColumn,
    episode: Int,
    row: ResolvedEpisode?,
    today: LocalDate
): Boolean {
    if (row != null) {
        if (row.airDate.isNullOrBlank()) return true
        return isRatingCellUnaired(column.airDate, row.airDate, today)
    }
    // No listing yet: a future season is still known unaired; an absent listing
    // must not become focusable until it proves the cell is real.
    return isRatingCellUnaired(column.airDate, null, today)
}

/** E5: spoiler-free hides both score and watched mark until watched or reveal. */
internal fun spoilerGridCellHidden(
    spoilerFree: Boolean,
    watched: Boolean,
    revealed: Boolean
): Boolean = spoilerFree && !watched && !revealed

/** E5: heat colour and number use the hidden answer, never a leaked band. */
internal fun shownGridScore(
    score: Double?,
    hidden: Boolean
): Double? = if (hidden) null else score


/** The focused cell inside the grid, plus the row remembered per column. */
internal data class RatingsGridFocusState(
    val seasonIndex: Int,
    val episode: Int,
    val remembered: Map<Int, Int> = emptyMap()
)

internal enum class RatingsGridDirection { LEFT, RIGHT, UP, DOWN }

internal data class RatingsGridMove(
    val state: RatingsGridFocusState,
    val moved: Boolean
)

/**
 * 2D D-pad geometry, matching the painted cells exactly.
 *
 * Left/Right move one season at the same episode row, clamped to the target
 * season's last episode when it is shorter. The row left behind is remembered
 * so moving back returns to it when it exists. Edges clamp: an edge press
 * answers moved=false so the caller can consume it without moving focus.
 */
internal fun moveRatingsGridFocus(
    current: RatingsGridFocusState,
    direction: RatingsGridDirection,
    episodeCounts: List<Int>,
    selectable: (seasonIndex: Int, episode: Int) -> Boolean = { _, _ -> true }
): RatingsGridMove {
    if (episodeCounts.isEmpty()) return RatingsGridMove(current, false)
    val index = current.seasonIndex.coerceIn(0, episodeCounts.lastIndex)
    val count = episodeCounts[index]
    val episode = current.episode.coerceIn(1, count.coerceAtLeast(1))
    fun allowed(seasonIndex: Int, ep: Int): Boolean =
        ep in 1..episodeCounts[seasonIndex].coerceAtLeast(1) &&
            selectable(seasonIndex, ep)
    return when (direction) {
        RatingsGridDirection.LEFT,
        RatingsGridDirection.RIGHT -> {
            val step = if (direction == RatingsGridDirection.LEFT) -1 else 1
            var targetIndex = index + step
            var carried = current.remembered + (index to episode)
            var targetEpisode: Int? = null
            while (targetIndex in episodeCounts.indices) {
                val desired = carried[targetIndex] ?: episode
                var candidate = desired.coerceIn(1, episodeCounts[targetIndex].coerceAtLeast(1))
                // E4: walk past placeholder rows in the direction of travel.
                val scanStep = if (desired > episode) 1 else -1
                while (candidate in 1..episodeCounts[targetIndex]) {
                    if (allowed(targetIndex, candidate)) {
                        targetEpisode = candidate
                        break
                    }
                    candidate += scanStep
                }
                if (targetEpisode != null) break
                targetIndex += step
            }
            if (targetIndex !in episodeCounts.indices || targetEpisode == null) {
                RatingsGridMove(current, false)
            } else {
                RatingsGridMove(
                    RatingsGridFocusState(
                        seasonIndex = targetIndex,
                        episode = targetEpisode,
                        remembered = carried + (targetIndex to targetEpisode)
                    ),
                    moved = true
                )
            }
        }
        RatingsGridDirection.UP -> {
            var next = episode - 1
            while (next >= 1 && !allowed(index, next)) next--
            if (next < 1) {
                RatingsGridMove(current, false)
            } else {
                RatingsGridMove(
                    RatingsGridFocusState(
                        seasonIndex = index,
                        episode = next,
                        remembered = current.remembered + (index to next)
                    ),
                    moved = true
                )
            }
        }
        RatingsGridDirection.DOWN -> {
            var next = episode + 1
            while (next <= count && !allowed(index, next)) next++
            if (next > count) {
                RatingsGridMove(current, false)
            } else {
                RatingsGridMove(
                    RatingsGridFocusState(
                        seasonIndex = index,
                        episode = next,
                        remembered = current.remembered + (index to next)
                    ),
                    moved = true
                )
            }
        }
    }
}

/**
 * First entry lands on S1E1 when S1 is a column; when S1 is absent it lands on
 * the first scored cell in column/episode order. With no scores at all it
 * lands on the first cell. Null only when there are no columns.
 */
internal fun initialRatingsGridFocus(
    columns: List<RatingSeasonColumn>,
    source: RatingsSource,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    today: LocalDate,
    selectable: (seasonIndex: Int, episode: Int) -> Boolean = { _, _ -> true }
): RatingsGridFocusState? {
    if (columns.isEmpty()) return null
    val s1Index = columns.indexOfFirst { it.seasonNumber == 1 }
    if (s1Index >= 0) {
        if (selectable(s1Index, 1)) {
            return RatingsGridFocusState(seasonIndex = s1Index, episode = 1)
        }
        for (episode in 2..columns[s1Index].episodeCount) {
            if (selectable(s1Index, episode)) {
                return RatingsGridFocusState(seasonIndex = s1Index, episode = episode)
            }
        }
    }
    val ratings = ratingsMapFor(source, imdbRatings, malRatings)
    columns.forEachIndexed { index, column ->
        for (episode in 1..column.episodeCount) {
            if (!selectable(index, episode)) continue
            if (
                ratingCellScore(
                    column = column,
                    episode = episode,
                    ratings = ratings,
                    episodeAirDate = null,
                    today = today
                ) != null
            ) {
                return RatingsGridFocusState(seasonIndex = index, episode = episode)
            }
        }
    }
    columns.forEachIndexed { index, column ->
        for (episode in 1..column.episodeCount) {
            if (selectable(index, episode)) {
                return RatingsGridFocusState(seasonIndex = index, episode = episode)
            }
        }
    }
    return RatingsGridFocusState(seasonIndex = 0, episode = 1)
}

/**
 * Counts the grid's cells (every existing episode in every shown column) and
 * the scored cells (the cells that actually print a score after missing,
 * zero/negative and unaired suppression).
 */
internal fun ratingsGridCounts(
    columns: List<RatingSeasonColumn>,
    source: RatingsSource,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    today: LocalDate
): Pair<Int, Int> {
    val ratings = ratingsMapFor(source, imdbRatings, malRatings)
    var cells = 0
    var scored = 0
    columns.forEach { column ->
        val episodes = episodesBySeason[column.seasonNumber].orEmpty()
        for (episode in 1..column.episodeCount) {
            cells++
            val row = episodes.firstOrNull { it.episodeNumber == episode }
            val placeholder = isRatingCellPlaceholder(
                column,
                episode,
                episodesBySeason,
                today
            )
            if (ratingCellScore(column, episode, ratings, row?.airDate, today, placeholder) != null) {
                scored++
            }
        }
    }
    return cells to scored
}

/**
 * Watched overlay map for the grid: derived once per data change from the
 * ACTIVE profile's sets, never per focus move. Another profile's state never
 * enters these inputs.
 */
internal fun ratingsWatchedCells(
    parentId: String,
    columns: List<RatingSeasonColumn>,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    completedEpisodeIds: Set<String>,
    watchedEpisodeKeys: Set<String>,
    simklWatchedEpisodes: Set<Pair<Int, Int>>
): Map<Pair<Int, Int>, Boolean> {
    val out = HashMap<Pair<Int, Int>, Boolean>()
    columns.forEach { column ->
        val watchedSet = WatchedEpisodeState.effectiveWatchedEpisodesForSeason(
            parentId = parentId,
            season = column.seasonNumber,
            simklWatchedEpisodes = simklWatchedEpisodes,
            watchedEpisodeKeys = watchedEpisodeKeys
        )
        val streamByEpisode = episodesBySeason[column.seasonNumber]
            .orEmpty()
            .associate { it.episodeNumber to it.streamId }
        for (episode in 1..column.episodeCount) {
            val streamId = streamByEpisode[episode]
            val watched = episode in watchedSet ||
                (!streamId.isNullOrBlank() && streamId in completedEpisodeIds) ||
                computeEpisodeWatched(
                    parentId = parentId,
                    season = column.seasonNumber,
                    episode = episode,
                    episodeStreamId = streamId,
                    completedIds = completedEpisodeIds,
                    watchedKeys = watchedEpisodeKeys
                )
            if (watched) out[column.seasonNumber to episode] = true
        }
    }
    return out
}

/** H3: a focus ring that keeps contrast against every heat colour, both themes. */
internal fun ratingCellFocusRingArgb(backgroundArgb: Long): Long {
    fun channel(shift: Int): Double {
        val v = ((backgroundArgb shr shift) and 0xFFL) / 255.0
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    val lum = 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    val whiteContrast = 1.05 / (lum + 0.05)
    val blackContrast = (lum + 0.05) / 0.05
    return if (whiteContrast >= blackContrast) 0xFFFFFFFFL else 0xFF0A0A0AL
}

/** The focused cell remembered per Detail session (leave tabs and return). */
internal object DetailRatingsMemory {

    const val MAX_ENTRIES = 32
    private val lock = Any()
    private val states = object : LinkedHashMap<String, RatingsGridFocusState>(
        MAX_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, RatingsGridFocusState>?
        ): Boolean = size > MAX_ENTRIES
    }

    fun read(detailKey: String): RatingsGridFocusState? =
        synchronized(lock) { states[profileScopedDetailKey(detailKey)] }

    fun record(detailKey: String, state: RatingsGridFocusState) {
        synchronized(lock) { states[profileScopedDetailKey(detailKey)] = state }
    }

    fun reset() {
        synchronized(lock) { states.clear() }
    }
}
