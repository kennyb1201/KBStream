package com.kennyb1201.kbstream.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.data.tvdb.shownEpisode
import com.kennyb1201.kbstream.data.tvdb.shownSeason
import com.kennyb1201.kbstream.ui.components.formatRuntimeMinutes
import com.kennyb1201.kbstream.ui.theme.KBAccentFocus
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import java.time.LocalDate
import kotlinx.coroutines.delay

private val RATINGS_CELL_WIDTH = 64.dp
private val RATINGS_CELL_HEIGHT = 38.dp
private val RATINGS_CELL_GAP = 6.dp
private val RATINGS_GUTTER_WIDTH = 44.dp
private val RATINGS_SEASON_HEADER_HEIGHT = 28.dp
private val RATINGS_PANEL_STILL_HEIGHT = 96.dp
private const val RATINGS_PANEL_WIDTH_DP = 304

/**
 * The series-only Ratings tab: whole-series heatmap on the right, focused
 * episode info panel on the left. One semantic source per grid, labelled.
 */
@Composable
internal fun DetailRatingsTab(
    detailKey: String,
    columns: List<RatingSeasonColumn>,
    source: RatingsSource,
    imdbRatings: Map<Int, Map<Int, Double>>,
    malRatings: Map<Int, Map<Int, Double>>,
    today: LocalDate,
    episodesBySeason: Map<Int, List<ResolvedEpisode>>,
    onRequestSeason: (Int) -> Unit,
    spoilerFree: Boolean,
    parentId: String,
    completedEpisodeIds: Set<String>,
    watchedEpisodeKeys: Set<String>,
    simklWatchedEpisodes: Set<Pair<Int, Int>>,
    startedStreamIds: Set<String>,
    onCellPress: (season: Int, episode: Int) -> Unit,
    onFocusMoved: () -> Unit,
    onExitToStrip: () -> Unit,
    gridFocusRequester: FocusRequester,
    loadingSeasons: Set<Int> = emptySet(),
    modifier: Modifier = Modifier
) {
    val ratings = remember(source, imdbRatings, malRatings) {
        ratingsMapFor(source, imdbRatings, malRatings)
    }
    // H2: per-season episode lookup once per listing change, never per cell.
    val episodesIndex = remember(episodesBySeason) {
        episodesBySeason.mapValues { (_, episodes) ->
            episodes.associateBy { it.episodeNumber }
        }
    }
    val counts = remember(columns) { columns.map { it.episodeCount } }
    val rowCount = remember(columns) { maxRatingEpisodeCount(columns) }
    fun placeholderAt(seasonIndex: Int, episode: Int): Boolean {
        val column = columns.getOrNull(seasonIndex) ?: return true
        return isRatingCellPlaceholderIndexed(
            column,
            episode,
            episodesIndex[column.seasonNumber],
            today
        )
    }
    val selectable: (Int, Int) -> Boolean = { seasonIndex, episode ->
        !placeholderAt(seasonIndex, episode)
    }
    var gridRevealed by remember(detailKey) { mutableStateOf(false) }
    val watchedCells = remember(
        parentId,
        columns,
        episodesBySeason,
        completedEpisodeIds,
        watchedEpisodeKeys,
        simklWatchedEpisodes
    ) {
        ratingsWatchedCells(
            parentId = parentId,
            columns = columns,
            episodesBySeason = episodesBySeason,
            completedEpisodeIds = completedEpisodeIds,
            watchedEpisodeKeys = watchedEpisodeKeys,
            simklWatchedEpisodes = simklWatchedEpisodes
        )
    }
    fun validForColumns(state: RatingsGridFocusState): Boolean =
        columns.getOrNull(state.seasonIndex)?.let { col ->
            state.episode in 1..col.episodeCount
        } == true
    var focus by remember(detailKey) {
        mutableStateOf(
            DetailRatingsMemory.read(detailKey)?.takeIf {
                columns.isEmpty() || validForColumns(it)
            }
                ?: initialRatingsGridFocus(
                    columns,
                    source,
                    imdbRatings,
                    malRatings,
                    today,
                    selectable
                )
                ?: RatingsGridFocusState(0, 1)
        )
    }
    var focusInitialized by remember(detailKey) {
        mutableStateOf(columns.isNotEmpty() || DetailRatingsMemory.read(detailKey) != null)
    }
    var settled by remember { mutableStateOf(focus) }
    var focused by remember { mutableStateOf(false) }
    val hScroll = rememberScrollState()
    val vList = rememberLazyListState()
    val density = LocalDensity.current
    val cellStridePx = with(density) { (RATINGS_CELL_WIDTH + RATINGS_CELL_GAP).roundToPx() }
    val cellPx = with(density) { RATINGS_CELL_WIDTH.roundToPx() }
    val gapPx = with(density) { RATINGS_CELL_GAP.roundToPx() }
    val columnsWidthPx = with(density) {
        (
            RATINGS_CELL_WIDTH.toPx() * columns.size +
                RATINGS_CELL_GAP.toPx() * (columns.size - 1).coerceAtLeast(0)
            ).toInt()
    }
    // H2: only the columns in the viewport (plus one overscan on each side)
    // compose; spacers keep the full scroll width and header alignment exact.
    val visibleColumns = if (columns.isEmpty()) {
        IntRange.EMPTY
    } else {
        val viewport = if (hScroll.viewportSize > 0) hScroll.viewportSize else cellStridePx * 6
        val first = ((hScroll.value / cellStridePx) - 1).coerceIn(0, columns.lastIndex)
        val last = (((hScroll.value + viewport) / cellStridePx) + 1)
            .coerceIn(first, columns.lastIndex)
        first..last
    }

    fun record(next: RatingsGridFocusState) {
        focus = next
        DetailRatingsMemory.record(detailKey, next)
    }

    LaunchedEffect(columns, source) {
        if (columns.isEmpty()) return@LaunchedEffect
        if (!focusInitialized || !validForColumns(focus)) {
            val next = DetailRatingsMemory.read(detailKey)
                ?.takeIf(::validForColumns)
                ?: initialRatingsGridFocus(
                    columns,
                    source,
                    imdbRatings,
                    malRatings,
                    today,
                    selectable
                )
            if (next != null) {
                record(next)
                settled = next
                focusInitialized = true
            }
        }
    }

    // Focus moves the ring immediately; the info panel updates on settle, not
    // on every key-repeat tick.
    LaunchedEffect(focus) {
        if (columns.isNotEmpty()) DetailRatingsMemory.record(detailKey, focus)
        delay(120)
        settled = focus
    }

    val settledColumn = columns.getOrNull(settled.seasonIndex)
    LaunchedEffect(settledColumn?.seasonNumber, columns) {
        val season = settledColumn?.seasonNumber ?: return@LaunchedEffect
        if (episodesBySeason[season] == null) onRequestSeason(season)
    }

    // Minimal scroll to keep the focused cell fully visible under the sticky
    // header and gutter.
    LaunchedEffect(focus.seasonIndex, focus.episode, columns) {
        if (columns.isEmpty()) return@LaunchedEffect
        val viewport = hScroll.viewportSize
        if (viewport > 0) {
            val start = focus.seasonIndex * cellStridePx
            val end = start + cellPx
            val target = when {
                start < hScroll.value -> start
                end > hScroll.value + viewport -> end - viewport
                else -> null
            }
            if (target != null) {
                hScroll.scrollTo(target.coerceIn(0, hScroll.maxValue))
            }
        }
        val rowIndex = focus.episode - 1
        val visible = vList.layoutInfo.visibleItemsInfo.firstOrNull { it.index == rowIndex }
        if (visible != null) {
            val viewportHeight = vList.layoutInfo.viewportEndOffset -
                vList.layoutInfo.viewportStartOffset
            when {
                visible.offset < 0 -> vList.scrollBy(visible.offset.toFloat())
                visible.offset + visible.size > viewportHeight ->
                    vList.scrollBy((visible.offset + visible.size - viewportHeight).toFloat())
            }
        } else if (rowIndex >= 0) {
            vList.scrollToItem(rowIndex)
        }
    }

    fun move(direction: RatingsGridDirection) {
        val result = moveRatingsGridFocus(focus, direction, counts, selectable)
        if (result.moved) {
            onFocusMoved()
            record(result.state)
        }
    }

    fun handleKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        return when (event.key) {
            Key.DirectionLeft -> {
                move(RatingsGridDirection.LEFT)
                true
            }
            Key.DirectionRight -> {
                move(RatingsGridDirection.RIGHT)
                true
            }
            Key.DirectionUp -> {
                if (focus.episode <= 1) {
                    onExitToStrip()
                } else {
                    move(RatingsGridDirection.UP)
                }
                true
            }
            Key.DirectionDown -> {
                // Edges are consumed with focus unmoved (no dead press).
                move(RatingsGridDirection.DOWN)
                true
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                val column = columns.getOrNull(focus.seasonIndex)
                if (column != null && focus.episode in 1..column.episodeCount &&
                    !placeholderAt(focus.seasonIndex, focus.episode)
                ) {
                    onCellPress(column.seasonNumber, focus.episode)
                }
                true
            }
            else -> false
        }
    }

    BackHandler(enabled = focused) { onExitToStrip() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Info panel: fixed width on the left, content budgeted to fit the
        // height the page gives the tab.
        Column(
            modifier = Modifier
                .width(RATINGS_PANEL_WIDTH_DP.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.ratings_grid_title, source.label),
                color = KBAccentText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.ratings_grid_source_label, source.label),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
            settledColumn?.let { column ->
                key(column.seasonNumber, settled.episode) {
                    val episodeNumber = settled.episode.coerceIn(1, column.episodeCount)
                    val episode = episodesIndex[column.seasonNumber]?.get(episodeNumber)
                    val placeholder = placeholderAt(settled.seasonIndex, episodeNumber)
                    val rawScore = ratingCellScore(
                        column = column,
                        episode = episodeNumber,
                        ratings = ratings,
                        episodeAirDate = episode?.airDate,
                        today = today,
                        placeholder = placeholder
                    )
                    val watched = watchedCells[column.seasonNumber to episodeNumber] == true
                    val score = shownGridScore(
                        rawScore,
                        spoilerGridCellHidden(spoilerFree, watched, gridRevealed)
                    )
                    val started = episode?.streamId?.let { it in startedStreamIds } == true
                    val hideSpoilers = !gridRevealed && spoilerFree &&
                        SpoilerFree.hidesIdentity(
                            enabled = true,
                            watched = watched,
                            started = started
                        )
                    val shownSeason = episode?.shownSeason(column.seasonNumber)
                        ?: column.seasonNumber
                    val shownEpisode = episode?.shownEpisode(column.seasonNumber)
                        ?: episodeNumber
                    val scoreText = if (score != null) {
                        stringResource(
                            R.string.ratings_grid_dot_join,
                            ratingCellDisplay(score),
                            source.label
                        )
                    } else {
                        ratingCellDisplay(score)
                    }
                    val episodeTitle = episode?.name?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.ratings_grid_episode_fallback, shownEpisode)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (episode == null && column.seasonNumber in loadingSeasons) {
                            Text(
                                text = stringResource(R.string.detail_placeholder_ratings_loading),
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.ratings_grid_season_episode,
                                    shownSeason,
                                    shownEpisode
                                ),
                                color = KBTextHi,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = scoreText,
                                color = KBTextHi,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (spoilerFree && !gridRevealed) {
                            Text(
                                text = stringResource(R.string.detail_reveal_spoiler),
                                color = KBAccentText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .focusable()
                                    .clickable { gridRevealed = true }
                            )
                        }
                        if (episode != null) {
                            if (!hideSpoilers) {
                                Text(
                                    text = episodeTitle,
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val metaParts = listOfNotNull(
                                episode.airDate?.takeIf { it.isNotBlank() }
                                    ?.let { formatEpisodeAirDate(it) },
                                episode.runtimeMinutes?.takeIf { it > 0 }
                                    ?.let { formatRuntimeMinutes(it) }
                            )
                            val meta = when (metaParts.size) {
                                0 -> ""
                                1 -> metaParts[0]
                                else -> stringResource(
                                    R.string.ratings_grid_dot_join,
                                    metaParts[0],
                                    metaParts[1]
                                )
                            }
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!hideSpoilers && !episode.thumbnail.isNullOrBlank()) {
                                AsyncImage(
                                    model = episode.thumbnail,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(RATINGS_PANEL_STILL_HEIGHT)
                                        .clip(KBShapeSmall)
                                        .background(KBSurface)
                                )
                            }
                            if (!hideSpoilers && !episode.overview.isNullOrBlank()) {
                                Text(
                                    text = episode.overview,
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // The grid: sticky season header, sticky episode gutter, lazy rows,
        // fixed cell size (short grids sit top-left at natural size).
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .focusRequester(gridFocusRequester)
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .onPreviewKeyEvent(::handleKey)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Sticky season header.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(RATINGS_GUTTER_WIDTH))
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(hScroll),
                        horizontalArrangement = Arrangement.spacedBy(RATINGS_CELL_GAP)
                    ) {
                        if (visibleColumns.first > 0) {
                            Spacer(
                                modifier = Modifier.width(
                                    with(density) {
                                        (visibleColumns.first * cellStridePx - gapPx)
                                            .coerceAtLeast(0).toDp()
                                    }
                                )
                            )
                        }
                        for (columnIndex in visibleColumns) {
                            val column = columns[columnIndex]
                            Box(
                                modifier = Modifier
                                    .width(RATINGS_CELL_WIDTH)
                                    .height(RATINGS_SEASON_HEADER_HEIGHT),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.ratings_grid_season,
                                        column.seasonNumber
                                    ),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (visibleColumns.last < columns.lastIndex) {
                            Spacer(
                                modifier = Modifier.width(
                                    with(density) {
                                        (columnsWidthPx - (visibleColumns.last + 1) * cellStridePx)
                                            .coerceAtLeast(0).toDp()
                                    }
                                )
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(KBHairline)
                )
                // Lazy episode rows with the episode-number gutter on the left.
                LazyColumn(
                    state = vList,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(
                        count = rowCount,
                        key = { it },
                        contentType = { "ratings-row" }
                    ) { rowIndex ->
                        val episodeNumber = rowIndex + 1
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(RATINGS_GUTTER_WIDTH)
                                    .height(RATINGS_CELL_HEIGHT),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.ratings_grid_episode,
                                        episodeNumber
                                    ),
                                    color = KBTextLo,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(hScroll),
                                horizontalArrangement = Arrangement.spacedBy(RATINGS_CELL_GAP)
                            ) {
                                if (visibleColumns.first > 0) {
                                    Spacer(
                                        modifier = Modifier.width(
                                            with(density) {
                                                (visibleColumns.first * cellStridePx - gapPx)
                                                    .coerceAtLeast(0).toDp()
                                            }
                                        )
                                    )
                                }
                                for (columnIndex in visibleColumns) {
                                    val column = columns[columnIndex]
                                    if (episodeNumber <= column.episodeCount) {
                                        val episode = episodesIndex[column.seasonNumber]
                                            ?.get(episodeNumber)
                                        val placeholder =
                                            placeholderAt(columnIndex, episodeNumber)
                                        val rawScore = ratingCellScore(
                                            column = column,
                                            episode = episodeNumber,
                                            ratings = ratings,
                                            episodeAirDate = episode?.airDate,
                                            today = today,
                                            placeholder = placeholder
                                        )
                                        val cellWatched = watchedCells[
                                            column.seasonNumber to episodeNumber
                                        ] == true
                                        val hidden = spoilerGridCellHidden(
                                            spoilerFree,
                                            cellWatched,
                                            gridRevealed
                                        )
                                        val cellFocused =
                                            !placeholder &&
                                                columnIndex == focus.seasonIndex &&
                                                episodeNumber == focus.episode
                                        RatingHeatCell(
                                            score = shownGridScore(rawScore, hidden),
                                            focused = cellFocused && focused,
                                            watched = cellWatched && !hidden,
                                            season = column.seasonNumber,
                                            episode = episodeNumber,
                                            hidden = hidden
                                        )
                                    } else {
                                        // A non-existent episode is blank space,
                                        // never a neutral cell and never focusable.
                                        Spacer(
                                            modifier = Modifier
                                                .width(RATINGS_CELL_WIDTH)
                                                .height(RATINGS_CELL_HEIGHT)
                                        )
                                    }
                                }
                                if (visibleColumns.last < columns.lastIndex) {
                                    Spacer(
                                        modifier = Modifier.width(
                                            with(density) {
                                                (columnsWidthPx - (visibleColumns.last + 1) * cellStridePx)
                                                    .coerceAtLeast(0).toDp()
                                            }
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
            RatingHeatLegend(modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** The legend row: same five semantic steps and ranges as [ratingHeatStep]. */
@Composable
internal fun RatingHeatLegend(modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    Row(
        modifier = modifier.horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ratingHeatLegendEntries().forEach { entry ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(14.dp)
                        .clip(KBShapeSmall)
                        .background(Color(entry.step.backgroundArgb))
                )
                Text(
                    text = entry.range,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

/** One numbered rating cell. The number is always printed, never colour-only. */
@Composable
private fun RatingHeatCell(
    score: Double?,
    focused: Boolean,
    watched: Boolean,
    season: Int = 0,
    episode: Int = 0,
    hidden: Boolean = false
) {
    val step = ratingHeatStep(score)
    val background = step?.let { Color(it.backgroundArgb) } ?: KBSurfaceRaised
    val foreground = step?.let { Color(it.foregroundArgb) } ?: KBTextLo
    val shape = KBShapeSmall
    val watchedGlyph = "✓"
    val ringColor = Color(ratingCellFocusRingArgb(background.toArgb().toLong() and 0xFFFFFFFFL))
    val cellDescription = buildString {
        if (season > 0 && episode > 0) {
            append(stringResource(R.string.ratings_grid_season_episode, season, episode))
            append(" · ")
        }
        append(
            when {
                hidden -> stringResource(R.string.ratings_grid_score_hidden)
                score != null -> ratingCellDisplay(score)
                else -> stringResource(R.string.ratings_grid_no_score)
            }
        )
        if (watched) {
            append(" · ")
            append(stringResource(R.string.badge_watched))
        }
    }
    Box(
        modifier = Modifier
            .width(RATINGS_CELL_WIDTH)
            .height(RATINGS_CELL_HEIGHT)
            .clip(shape)
            .background(background)
            .then(
                if (focused) {
                    Modifier
                        .border(BorderStroke(3.dp, ringColor), shape)
                        .padding(1.dp)
                        .border(BorderStroke(1.dp, KBAccentFocus), shape)
                } else {
                    Modifier.border(BorderStroke(1.dp, KBHairline), shape)
                }
            )
            .semantics {
                contentDescription = cellDescription
                selected = focused
            }
            .padding(2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = ratingCellDisplay(score),
            color = foreground,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        if (watched) {
            Text(
                text = watchedGlyph,
                color = foreground,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}
