package com.kennyb1201.kbstream.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import com.kennyb1201.kbstream.ui.components.TrackFocusSteps
import com.kennyb1201.kbstream.ui.components.TrackScrollFrames
import com.kennyb1201.kbstream.ui.components.rememberIdleLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.StudioItem
import com.kennyb1201.kbstream.data.tmdb.StudioSection
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.components.InfiniteScrollGridEffect
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.PosterCard
import com.kennyb1201.kbstream.ui.components.PosterGridLandingSpec
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.posterCardLabel
import com.kennyb1201.kbstream.ui.components.rememberPosterSize
import com.kennyb1201.kbstream.ui.theme.KBFocusCard
import com.kennyb1201.kbstream.ui.theme.KBFocusGlow
import com.kennyb1201.kbstream.ui.theme.KBFocusRowInset
import com.kennyb1201.kbstream.ui.theme.KBScreenEdge
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * Full-screen grid for one Browse rail (the long-press Open in Grid action).
 *
 * Uses the same poster tile and watched badges as the rail itself. A card
 * press hands the item and its position to [onOpen], so the caller can raise
 * the normal Browse return record before opening Detail. Back closes the grid
 * and the caller restores focus to the card that opened it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowseRailSeeAllGrid(
    title: String,
    section: StudioSection,
    resolvedIds: Map<String, String>,
    watchedKeys: Set<String>,
    partialWatchedKeys: Set<String>,
    lookupKey: (Int, String) -> String,
    watchedKey: (String, String) -> String,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadFailed: Boolean = false,
    pagingKey: Any? = null,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
    onOpen: (StudioItem, Int) -> Unit
) {
    BackHandler(onBack = onBack)
    val posterSize = rememberPosterSize()
    val gridState = rememberIdleLazyGridState()
    val density = LocalDensity.current
    var browseWalkStep by remember { mutableStateOf(0) }
    TrackScrollFrames(label = "browse", state = gridState)
    TrackFocusSteps(label = "browse", step = { browseWalkStep })
    val landingSpec = remember(density) {
        PosterGridLandingSpec(
            insetPx = with(density) { KBFocusRowInset.toPx() },
            glowPx = with(density) { KBFocusGlow.toPx() },
            focusedScale = KBFocusCard
        )
    }
    val firstRequester = remember { FocusRequester() }
    var focusedOnce by remember(section.title) { mutableStateOf(false) }
    InfiniteScrollGridEffect(
        gridState = gridState,
        itemCount = section.items.size,
        hasMore = hasMore && !loadFailed,
        isLoadingMore = isLoadingMore,
        pagingKey = pagingKey,
        onLoadMore = onLoadMore
    )

    LaunchedEffect(section.items.size) {
        if (!focusedOnce && section.items.isNotEmpty()) {
            focusedOnce = true
            runCatching { firstRequester.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .focusGroup()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) browseWalkStep++
                false
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = KBScreenEdge, end = KBScreenEdge, top = 20.dp, bottom = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .kbHeading()
            )
            Spacer(modifier = Modifier.width(16.dp))
            KBButton(label = stringResource(R.string.action_close), onClick = onBack)
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides landingSpec) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = posterSize.width + 20.dp),
            state = gridState,
            // D5: top room for the 12dp focus glow on the first row.
            contentPadding = PaddingValues(
                start = KBScreenEdge,
                end = KBScreenEdge,
                top = KBFocusRowInset,
                bottom = 28.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            itemsIndexed(
                items = section.items,
                key = { _, item -> "${item.mediaType}:${item.item.id}" }
            ) { index, studioItem ->
                val normalizedType = when (studioItem.mediaType.lowercase()) {
                    "tv", "series" -> "series"
                    else -> "movie"
                }
                val tmdbKeyId = "tmdb:${studioItem.item.id}"
                val imdbId = resolvedIds[lookupKey(studioItem.item.id, normalizedType)]
                val watched = imdbId?.let {
                    watchedKey(it, normalizedType) in watchedKeys
                } == true || watchedKey(tmdbKeyId, normalizedType) in watchedKeys
                val partial = !watched && (
                    imdbId?.let {
                        watchedKey(it, normalizedType) in partialWatchedKeys
                    } == true || watchedKey(tmdbKeyId, normalizedType) in partialWatchedKeys
                    )

                PosterCard(
                    posterUrl = studioItem.item.posterPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "${TmdbRepository.POSTER_BASE}$it" },
                    contentDescription = posterCardLabel(
                        title = studioItem.item.title ?: studioItem.item.name,
                        year = (studioItem.item.releaseDate
                            ?: studioItem.item.firstAirDate)?.take(4),
                        watched = watched,
                        partiallyWatched = partial
                    ) ?: "",
                    isWatched = watched,
                    isPartiallyWatched = partial,
                    onClick = { onOpen(studioItem, index) },
                    modifier = Modifier
                        .width(posterSize.width)
                        .height(posterSize.height)
                        .then(
                            if (index == 0) Modifier.focusRequester(firstRequester) else Modifier
                        )
                )
            }

            if (loadFailed) {
                item(key = "failed", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        KBButton(
                            label = stringResource(R.string.action_retry),
                            enabled = !isLoadingMore,
                            onClick = onLoadMore
                        )
                    }
                }
            }
        }
        }
    }
}
