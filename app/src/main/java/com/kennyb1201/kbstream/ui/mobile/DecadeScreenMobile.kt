package com.kennyb1201.kbstream.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.browse.decadeBrowseScreenKey
import com.kennyb1201.kbstream.ui.decade.DecadeViewModel
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/**
 * A decade page, for a finger.
 *
 * Same [DecadeViewModel], same genre chips (which re-run the decade's rails
 * through `onGenreSelected`), same poster-fan header built from the decade's
 * top titles. The sections and everything below them are
 * [SectionsBrowseMobile].
 */
@Composable
fun DecadeScreenMobile(
    decadeStart: Int,
    name: String,
    onBack: () -> Unit,
    onNavigateDetail: (String, String) -> Unit = { _, _ -> },
    viewModel: DecadeViewModel = hiltViewModel()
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
    val pagingStates by viewModel.pagingStates.collectAsStateWithLifecycle()
    val partialFailure by viewModel.partialFailure.collectAsStateWithLifecycle()
    val genres by viewModel.browseGenres.collectAsStateWithLifecycle()
    val selectedGenreId by viewModel.selectedGenreId.collectAsStateWithLifecycle()

    // Same argument list as the TV page, so the same-route guard behaves the
    // same way when Back restores the screen.
    LaunchedEffect(decadeStart, scopeEpoch) {
        viewModel.load(decadeStart, viewModel.selectedGenreId.value)
    }

    MobileTheme {
        SectionsBrowseMobile(
            header = SectionsHeader(
                eyebrow = stringResource(R.string.app_decade),
                title = name
            ),
            onBack = onBack,
            sectionsRaw = sections,
            isLoading = isLoading,
            error = error,
            screenKey = remember(decadeStart) { decadeBrowseScreenKey(decadeStart) },
            emptyText = stringResource(R.string.app_nothing_found_for, name),
            resolvedIds = resolvedIds,
            watchedKeys = watchedKeys,
            partialWatchedKeys = partialWatchedKeys,
            lookupKey = viewModel::lookupKey,
            watchedKey = viewModel::watchedKey,
            hideWatched = hideWatched,
            onToggleHideWatched = { viewModel.toggleHideWatched() },
            genres = genres,
            selectedGenreId = selectedGenreId,
            onSelectGenre = viewModel::onGenreSelected,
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
            onRetry = { viewModel.load(decadeStart, viewModel.selectedGenreId.value) },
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
