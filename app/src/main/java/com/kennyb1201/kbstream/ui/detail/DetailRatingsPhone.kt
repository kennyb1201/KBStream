package com.kennyb1201.kbstream.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import com.kennyb1201.kbstream.ui.components.touch.KBButton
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
import kotlinx.coroutines.launch

private val PHONE_RATINGS_CELL_WIDTH = 56.dp
private val PHONE_RATINGS_CELL_HEIGHT = 48.dp
private val PHONE_RATINGS_GAP = 6.dp
private val PHONE_RATINGS_GUTTER = 40.dp

/**
 * Phone Ratings tab: same grid, horizontally scrollable, info panel below. Tap
 * selects the cell and brings the panel into view; long-press opens the episode
 * menu.
 */
@Composable
internal fun DetailRatingsPhone(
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
    onLongPress: (season: Int, episode: Int) -> Unit,
    onSelectionMoved: () -> Unit,
    onPlayCell: (season: Int, episode: Int) -> Unit = { _, _ -> },
    onPlayCellManually: (season: Int, episode: Int) -> Unit = { _, _ -> },
    onToggleCellWatched: (season: Int, episode: Int, watched: Boolean) -> Unit =
        { _, _, _ -> },
    onGoToEpisode: (season: Int, episode: Int) -> Unit = { _, _ -> },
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
    val hScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val panelAnchor = remember { BringIntoViewRequester() }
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
    var selected by remember(detailKey) {
        mutableStateOf(
            DetailRatingsMemory.read(detailKey)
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
    LaunchedEffect(columns, source) {
        val valid = columns.getOrNull(selected.seasonIndex)?.let { col ->
            selected.episode in 1..col.episodeCount &&
                !placeholderAt(selected.seasonIndex, selected.episode)
        } == true
        if (!valid) {
            initialRatingsGridFocus(
                columns,
                source,
                imdbRatings,
                malRatings,
                today,
                selectable
            )?.let {
                selected = it
                DetailRatingsMemory.record(detailKey, it)
            }
        }
    }
    val selectedColumn = columns.getOrNull(selected.seasonIndex)
    LaunchedEffect(selectedColumn?.seasonNumber, columns) {
        val season = selectedColumn?.seasonNumber ?: return@LaunchedEffect
        if (episodesBySeason[season] == null) onRequestSeason(season)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.ratings_phone_title, source.label),
            color = KBAccentText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        // Sticky season header.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(modifier = Modifier.width(PHONE_RATINGS_GUTTER))
            Row(
                modifier = Modifier.horizontalScroll(hScroll),
                horizontalArrangement = Arrangement.spacedBy(PHONE_RATINGS_GAP)
            ) {
                columns.forEach { column ->
                    Box(
                        modifier = Modifier
                            .width(PHONE_RATINGS_CELL_WIDTH)
                            .height(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val shownSeason = episodesIndex[column.seasonNumber]
                            ?.get(1)
                            ?.shownSeason(column.seasonNumber)
                            ?: column.seasonNumber
                        Text(
                            text = stringResource(
                                R.string.ratings_phone_season_short,
                                shownSeason
                            ),
                            color = KBTextHi,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(rowCount, key = { it }) { index ->
                val episodeNumber = index + 1
                val rowShownEpisode = selectedColumn?.let { col ->
                    episodesIndex[col.seasonNumber]
                        ?.get(episodeNumber)
                        ?.shownEpisode(col.seasonNumber)
                } ?: episodeNumber
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(PHONE_RATINGS_GUTTER)
                            .height(PHONE_RATINGS_CELL_HEIGHT),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(
                                R.string.ratings_phone_episode_short,
                                rowShownEpisode
                            ),
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(hScroll),
                        horizontalArrangement = Arrangement.spacedBy(PHONE_RATINGS_GAP)
                    ) {
                        columns.forEachIndexed { columnIndex, column ->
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
                                val isSelected =
                                    !placeholder &&
                                        columnIndex == selected.seasonIndex &&
                                        episodeNumber == selected.episode
                                RatingPhoneCell(
                                    score = shownGridScore(rawScore, hidden),
                                    season = column.seasonNumber,
                                    episode = episodeNumber,
                                    watched = cellWatched && !hidden,
                                    hidden = hidden,
                                    selected = isSelected,
                                    onPlay = {
                                        onPlayCell(column.seasonNumber, episodeNumber)
                                    },
                                    onPlayManually = {
                                        onPlayCellManually(
                                            column.seasonNumber,
                                            episodeNumber
                                        )
                                    },
                                    onToggleWatched = {
                                        onToggleCellWatched(
                                            column.seasonNumber,
                                            episodeNumber,
                                            cellWatched
                                        )
                                    },
                                    onGoToDetails = {
                                        onGoToEpisode(column.seasonNumber, episodeNumber)
                                    },
                                    onClick = {
                                        if (!placeholder) {
                                            val next = RatingsGridFocusState(
                                                seasonIndex = columnIndex,
                                                episode = episodeNumber
                                            )
                                            selected = next
                                            DetailRatingsMemory.record(detailKey, next)
                                            onSelectionMoved()
                                            scope.launch {
                                                runCatching { panelAnchor.bringIntoView() }
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        if (!placeholder) {
                                            val next = RatingsGridFocusState(
                                                seasonIndex = columnIndex,
                                                episode = episodeNumber
                                            )
                                            selected = next
                                            DetailRatingsMemory.record(detailKey, next)
                                            onSelectionMoved()
                                            onLongPress(
                                                column.seasonNumber,
                                                episodeNumber
                                            )
                                        }
                                    }
                                )
                            } else {
                                Spacer(
                                    modifier = Modifier
                                        .width(PHONE_RATINGS_CELL_WIDTH)
                                        .height(PHONE_RATINGS_CELL_HEIGHT)
                                )
                            }
                        }
                    }
                }
            }
        }
        RatingHeatLegend(modifier = Modifier.padding(top = 4.dp))
        // Info panel below the grid. The wrapper is the bring-into-view anchor
        // a tap scrolls to; it stays stable while the selected content changes.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(panelAnchor)
        ) {
        selectedColumn?.let { column ->
            key(column.seasonNumber, selected.episode) {
                val episodeNumber = selected.episode.coerceIn(1, column.episodeCount)
                val episode = episodesIndex[column.seasonNumber]?.get(episodeNumber)
                val placeholder = placeholderAt(selected.seasonIndex, episodeNumber)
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (episode == null && column.seasonNumber in loadingSeasons) {
                        Text(
                            text = stringResource(R.string.detail_placeholder_ratings_loading),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (spoilerFree && !gridRevealed) {
                        Text(
                            text = stringResource(R.string.detail_reveal_spoiler),
                            color = KBAccentText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { gridRevealed = true }
                        )
                    }
                    val displayScore = ratingCellDisplay(score)
                    val scoreLine = if (score != null) {
                        stringResource(
                            R.string.ratings_phone_score_source,
                            displayScore,
                            source.label
                        )
                    } else {
                        displayScore
                    }
                    Text(
                        text = stringResource(
                            R.string.ratings_phone_season_episode,
                            shownSeason,
                            shownEpisode
                        ),
                        color = KBTextHi,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = scoreLine,
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (episode != null) {
                        if (!hideSpoilers) {
                            Text(
                                text = episode.name?.takeIf { it.isNotBlank() }
                                    ?: stringResource(
                                        R.string.ratings_phone_episode_label,
                                        shownEpisode
                                    ),
                                color = KBTextHi,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val meta = listOfNotNull(
                            episode.airDate?.takeIf { it.isNotBlank() }
                                ?.let { formatEpisodeAirDate(it) },
                            episode.runtimeMinutes?.takeIf { it > 0 }
                                ?.let { formatRuntimeMinutes(it) }
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (!hideSpoilers && !episode.thumbnail.isNullOrBlank()) {
                            AsyncImage(
                                model = episode.thumbnail,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(KBShapeSmall)
                                    .background(KBSurface)
                            )
                        }
                        if (!hideSpoilers && !episode.overview.isNullOrBlank()) {
                            Text(
                                text = episode.overview,
                                color = KBTextLo,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KBButton(
                            label = stringResource(R.string.picker_play),
                            modifier = Modifier.weight(1f)
                        ) {
                            onPlayCell(column.seasonNumber, episodeNumber)
                        }
                        KBButton(
                            label = stringResource(R.string.action_go_to_details),
                            modifier = Modifier.weight(1f)
                        ) {
                            onGoToEpisode(column.seasonNumber, episodeNumber)
                        }
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RatingPhoneCell(
    score: Double?,
    watched: Boolean,
    selected: Boolean,
    season: Int = 0,
    episode: Int = 0,
    hidden: Boolean = false,
    onPlay: () -> Unit = {},
    onPlayManually: () -> Unit = {},
    onToggleWatched: () -> Unit = {},
    onGoToDetails: () -> Unit = {},
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val step = ratingHeatStep(score)
    val background = step?.let { Color(it.backgroundArgb) } ?: KBSurfaceRaised
    val foreground = step?.let { Color(it.foregroundArgb) } ?: KBTextLo
    val shape = KBShapeSmall
    val stateLabel = stringResource(
        if (watched) R.string.detail_mark_as_unwatched
        else R.string.detail_mark_as_watched
    )
    val episodeLabel = if (season > 0 && episode > 0) {
        stringResource(R.string.ratings_phone_season_episode, season, episode)
    } else {
        ""
    }
    val ringColor = Color(ratingCellFocusRingArgb(background.toArgb().toLong() and 0xFFFFFFFFL))
    val scoreLabel = when {
        hidden -> stringResource(R.string.ratings_grid_score_hidden)
        score != null -> ratingCellDisplay(score)
        else -> stringResource(R.string.ratings_grid_no_score)
    }
    Box(
        modifier = Modifier
            .width(PHONE_RATINGS_CELL_WIDTH)
            .height(PHONE_RATINGS_CELL_HEIGHT)
            .clip(shape)
            .background(background)
            .then(
                if (selected) {
                    Modifier
                        .border(BorderStroke(3.dp, ringColor), shape)
                        .padding(1.dp)
                        .border(BorderStroke(1.dp, KBAccentFocus), shape)
                } else {
                    Modifier.border(BorderStroke(1.dp, KBHairline), shape)
                }
            )
            .kbCustomActions(
                actions = listOf(
                    KBCustomAction(
                        label = stringResource(R.string.picker_play),
                        onAction = onPlay
                    ),
                    KBCustomAction(
                        label = stringResource(R.string.detail_play_manually),
                        onAction = onPlayManually
                    ),
                    KBCustomAction(
                        label = stringResource(
                            if (watched) R.string.detail_mark_as_unwatched
                            else R.string.detail_mark_as_watched
                        ),
                        onAction = onToggleWatched
                    ),
                    KBCustomAction(
                        label = stringResource(R.string.action_go_to_details),
                        onAction = onGoToDetails
                    )
                )
            )
            .semantics {
                role = Role.Button
                this.selected = selected
                contentDescription = buildString {
                    if (episodeLabel.isNotEmpty()) {
                        append(episodeLabel)
                        append(" · ")
                    }
                    append(scoreLabel)
                    if (watched) {
                        append(" · ")
                        append(stateLabel)
                    }
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = ratingCellDisplay(score),
            color = foreground,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        if (watched) {
            Text(
                text = stringResource(R.string.ratings_phone_watched_mark),
                color = foreground,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}
