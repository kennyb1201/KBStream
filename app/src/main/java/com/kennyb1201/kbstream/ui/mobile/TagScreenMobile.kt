package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.browse.tagBrowseScreenKey
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.tag.TagMediaFilter
import com.kennyb1201.kbstream.ui.tag.TagViewModel
import com.kennyb1201.kbstream.ui.tag.TagYearFilter
import com.kennyb1201.kbstream.ui.tag.applyTagCrossFilters
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * A genre or keyword page, for a finger.
 *
 * The same activity-scoped [TagViewModel] as the TV page: the rails it streams
 * in, its paging states, its watched and resolved-id sets, and the same
 * `resolveAndNavigate` / mark-as-watched calls. The layout, the header fan, the
 * hidden-title filter, the menu and the return record all come from
 * [SectionsBrowseMobile], so this page differs from a studio or a decade only
 * in the words on its header.
 *
 * The TV page's rail-scrolling focus restore has no touch twin: the record is
 * honoured by scrolling the grid to the card instead.
 *
 * The page lists BOTH media types (see [TagViewModel.load]), so it takes no
 * media type: a genre opened from a movie and the same genre opened from a
 * series are the same page and the same return-screen key (audit 2026-11-30,
 * B4).
 */
@Composable
fun TagScreenMobile(
    id: Int,
    name: String,
    isKeyword: Boolean,
    onBack: () -> Unit,
    onNavigateDetail: (String, String) -> Unit = { _, _ -> },
    viewModel: TagViewModel = hiltViewModel()
) {
    val sections by viewModel.sections.collectAsStateWithLifecycle()
    val scopeEpoch by viewModel.scopeEpoch.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    val partialWatchedKeys by viewModel.partialWatchedKeys.collectAsStateWithLifecycle()
    val resolvedIds by viewModel.resolvedIds.collectAsStateWithLifecycle()
    // The UNWATCHED chip's state (spec 2026-11-29, F2).
    val hideWatched by viewModel.hideWatched.collectAsStateWithLifecycle()
    val mediaFilter by viewModel.mediaFilter.collectAsStateWithLifecycle()
    val minRating by viewModel.minRating.collectAsStateWithLifecycle()
    val yearFilter by viewModel.yearFilter.collectAsStateWithLifecycle()
    val pagingStates by viewModel.pagingStates.collectAsStateWithLifecycle()
    val partialFailure by viewModel.partialFailure.collectAsStateWithLifecycle()
    val sectionsCross = remember(sections, mediaFilter, minRating, yearFilter) {
        applyTagCrossFilters(sections, mediaFilter, minRating, yearFilter)
    }

    LaunchedEffect(id, isKeyword, scopeEpoch) {
        viewModel.load(id, isKeyword)
    }

    MobileTheme {
        SectionsBrowseMobile(
            header = SectionsHeader(
                eyebrow = stringResource(
                    if (isKeyword) R.string.app_keyword else R.string.app_genre
                ),
                title = name
            ),
            onBack = onBack,
            sectionsRaw = sectionsCross,
            isLoading = isLoading,
            error = error,
            // The TV page's own key, built from the same three route fields.
            screenKey = remember(id, isKeyword) {
                tagBrowseScreenKey(id, isKeyword)
            },
            emptyText = stringResource(R.string.app_nothing_found_for, name),
            resolvedIds = resolvedIds,
            watchedKeys = watchedKeys,
            partialWatchedKeys = partialWatchedKeys,
            lookupKey = viewModel::lookupKey,
            watchedKey = viewModel::watchedKey,
            hideWatched = hideWatched,
            onToggleHideWatched = { viewModel.toggleHideWatched() },
            filterBar = {
                val mediaOptions = listOf(
                    TagMediaFilter.ALL to stringResource(R.string.search_all),
                    TagMediaFilter.MOVIES to stringResource(R.string.actor_movies),
                    TagMediaFilter.SERIES to stringResource(R.string.public_lists_series)
                )
                val ratingOptions = listOf(
                    null to stringResource(R.string.search_all),
                    7 to stringResource(R.string.tag_rating_7_plus),
                    8 to stringResource(R.string.tag_rating_8_plus)
                )
                val yearOptions = listOf(
                    TagYearFilter.ALL to stringResource(R.string.search_all),
                    TagYearFilter.Y2020S to stringResource(R.string.tag_year_2020s),
                    TagYearFilter.Y2010S to stringResource(R.string.tag_year_2010s),
                    TagYearFilter.BEFORE_2010 to stringResource(R.string.tag_year_before_2010)
                )
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(mediaOptions) { (filter, label) ->
                            TouchChoiceChip(
                                label = label,
                                selected = mediaFilter == filter,
                                onClick = { viewModel.setMediaFilter(filter) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ratingOptions) { (rating, label) ->
                            TouchChoiceChip(
                                label = label,
                                selected = minRating == rating,
                                onClick = { viewModel.setMinRating(rating) }
                            )
                        }
                        items(yearOptions) { (filter, label) ->
                            TouchChoiceChip(
                                label = label,
                                selected = yearFilter == filter,
                                onClick = { viewModel.setYearFilter(filter) }
                            )
                        }
                    }
                }
            },
            paging = { title ->
                val state = pagingStates[title]
                RailPaging(
                    hasMore = state?.hasMore == true,
                    isLoadingMore = state?.isLoadingMore == true,
                    loadFailed = state?.loadFailed == true,
                    pagingKey = state?.nextPage ?: 2
                )
            },
            partialFailure = partialFailure,
            onLoadMore = viewModel::loadMoreSection,
            onRetry = { viewModel.load(id, isKeyword) },
            onOpenItem = { item ->
                viewModel.resolveAndNavigate(
                    tmdbId = item.item.id,
                    mediaType = item.mediaType,
                    onNavigateDetail = onNavigateDetail
                )
            },
            onToggleWatched = { item, isWatched ->
                if (isWatched) {
                    viewModel.markUnwatched(item.item.id, item.mediaType)
                } else {
                    viewModel.markAsWatched(item.item.id, item.mediaType)
                }
            }
        )
    }
}
