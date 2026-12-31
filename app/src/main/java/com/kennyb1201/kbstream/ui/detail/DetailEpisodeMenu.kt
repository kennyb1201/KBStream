package com.kennyb1201.kbstream.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbCustomActions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.tmdb.TmdbCastMember
import com.kennyb1201.kbstream.data.watched.WatchedEpisodeState
import com.kennyb1201.kbstream.ui.components.PosterContextAction
import com.kennyb1201.kbstream.ui.components.HalfStarRatingDialog
import com.kennyb1201.kbstream.ui.components.PosterContextMenu
import com.kennyb1201.kbstream.ui.components.PosterMenuActionId
import com.kennyb1201.kbstream.ui.components.rememberKBFeedback

internal fun Modifier.episodeRowSemantics(actions: List<KBCustomAction>): Modifier =
    kbCustomActions(actions)

/**
 * The season's shared menu rows: used by the TV season menu, TV season
 * semantics, the phone season menu, and the phone season semantics so all four
 * offer the same rows in the same order with the same labels.
 */
internal fun seasonMenuActions(
    context: Context,
    seasonName: String,
    isSeasonWatched: Boolean,
    wholeSeriesWatched: Boolean,
    simklPageUrl: String?,
    onToggleSeason: () -> Unit,
    onToggleSeries: () -> Unit,
    onSimklOpened: () -> Unit,
    onRateSeason: (() -> Unit)? = null
): List<PosterContextAction> = listOf(
    PosterContextAction(
        label = context.getString(
            if (isSeasonWatched) R.string.detail_mark_as_unwatched else R.string.detail_mark_as_watched
        )
    ) { onToggleSeason() },
    PosterContextAction(
        label = context.getString(
            if (wholeSeriesWatched) {
                R.string.detail_mark_entire_series_as_unwatched
            } else {
                R.string.detail_mark_entire_series_as_watched
            }
        ),
        description = context.getString(
            if (wholeSeriesWatched) {
                R.string.detail_clear_every_season_on_this_device_and
            } else {
                R.string.detail_every_season_at_once_not_just_this
            }
        )
    ) { onToggleSeries() }
) + listOfNotNull(
    simklPageUrl?.let { url ->
        PosterContextAction(
            label = context.getString(R.string.detail_view_on_simkl),
            description = context.getString(R.string.detail_open_this_titles_page_on_simkl_com)
        ) {
            onSimklOpened()
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                // No browser on this box: the row is a link out.
            }
        }
    },
    onRateSeason?.let { open ->
        PosterContextAction(label = context.getString(R.string.season_rate_title)) { open() }
    }
)

/** The episode row's mark watched/unwatched action, shared with its menu. */
internal fun episodeRowSemanticsActions(
    context: Context,
    viewModel: DetailViewModel,
    season: Int,
    episode: Int,
    streamId: String,
    isWatched: Boolean,
    onSemanticsMark: ((Int, Int, String, String) -> Unit)? = null
): List<KBCustomAction> = listOf(
    run {
        val watchedLabel = context.getString(R.string.detail_mark_as_watched)
        val unwatchedLabel = context.getString(R.string.detail_mark_as_unwatched)
        // TalkBack marks in place: no scroll, no season change and no focus
        // move. The live region announces the new state using the existing
        // watched/unwatched label that the card already carries.
        val actionLabel = if (isWatched) unwatchedLabel else watchedLabel
        val announcement = if (isWatched) watchedLabel else unwatchedLabel
        KBCustomAction(label = actionLabel) {
            onSemanticsMark?.invoke(season, episode, streamId, announcement)
            if (isWatched) {
                viewModel.markEpisodeUnwatched(season, episode)
            } else {
                viewModel.markEpisodeWatched(season, episode, streamId)
            }
        }
    }
)

/** The episode row's Play Manually action, shared with its menu. */
internal fun episodePlayManuallySemantics(
    context: Context,
    onClick: () -> Unit
): KBCustomAction = KBCustomAction(
    label = context.getString(R.string.detail_play_manually),
    onAction = onClick
)

/**
 * The episode card's long-press menu, extracted from [DetailScreen] so the
 * screen composable stays under the JVM method-size limit.
 */
@Composable
internal fun DetailEpisodeMenuOverlay(
    target: EpisodeMenuTarget,
    id: String,
    type: String,
    displayName: String,
    year: Int? = null,
    poster: String?,
    description: String?,
    backdropUrl: String?,
    clearLogoUrl: String?,
    cast: List<TmdbCastMember>,
    airedEpisodesInSeason: Int,
    spoilerFreeEnabled: Boolean,
    wholeSeriesWatched: Boolean,
    wholeSeriesEpisodeNumbers: List<Pair<Int, List<Int>>>,
    simklWatchedEpisodes: Set<Pair<Int, Int>>,
    watchedEpisodeKeys: Set<String>,
    inProgressByStreamId: Map<String, WatchHistoryEntity>,
    resumeInfo: WatchHistoryEntity?,
    viewModel: DetailViewModel,
    onNavigateStreams: (
        StreamsTarget,
        String,
        String,
        String?,
        String?,
        String?,
        String?,
        List<TmdbCastMember>
    ) -> Unit,
    onClose: () -> Unit,
    onDismiss: () -> Unit,
    onMarkAction: () -> Unit = {},
    onHandFocusBack: () -> Unit
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val feedback = rememberKBFeedback()
    var showEpisodeRate by remember(target.season, target.episode) { mutableStateOf(false) }
    var showSeasonRate by remember(target.season) { mutableStateOf(false) }
    var ratingRevision by remember(target.season, target.episode) { mutableStateOf(0) }
    val ratingIds = remember(id) { listOf(id) }
    val activeProfile by com.kennyb1201.kbstream.data.sync.ProfileManager
        .activeProfile.collectAsState()
    val kidsLocalOnly = activeProfile?.kidsMaxAge != null
    val currentEpisodeRating = remember(ratingRevision, target.season, target.episode) {
        EpisodeRatingStore.ratingFor(
            context = context,
            mediaType = type,
            ids = ratingIds,
            title = displayName,
            year = year,
            season = target.season,
            episode = target.episode
        )
    }
    val currentSeasonRating = remember(ratingRevision, target.season) {
        EpisodeRatingStore.ratingFor(
            context = context,
            mediaType = type,
            ids = ratingIds,
            title = displayName,
            year = year,
            season = target.season,
            episode = null
        )
    }
    fun reportRating(stored: Boolean, value: Double?) {
        feedback.show(
            text = if (stored) {
                if (value == null) {
                    kbResources.getString(R.string.detail_rating_removed)
                } else {
                    kbResources.getString(
                        R.string.detail_rating_rated,
                        EpisodeRatingStore.formatRating(value)
                    )
                }
            } else {
                kbResources.getString(R.string.detail_rating_save_failed)
            },
            isError = !stored
        )
    }
    val seasonWatchedSet =
        WatchedEpisodeState
            .effectiveWatchedEpisodesForSeason(
                parentId = id,
                season = target.season,
                simklWatchedEpisodes =
                    simklWatchedEpisodes,
                watchedEpisodeKeys =
                    watchedEpisodeKeys
            )
    val isEpisodeWatched =
        target.episode in seasonWatchedSet
    val isSeasonWatched =
        target.seasonEpisodeNumbers.isNotEmpty() &&
            target.seasonEpisodeNumbers.all {
                it in seasonWatchedSet
            }

    val menuActions =
        buildList {
            add(
                PosterContextAction(
                    label = if (isEpisodeWatched) {
                        stringResource(R.string.detail_mark_as_unwatched)
                    } else {
                        stringResource(R.string.detail_mark_as_watched)
                    }
                ) {
                    val selected = target
                    onClose()
                    onMarkAction()
                    if (isEpisodeWatched) {
                        viewModel.markEpisodeUnwatched(
                            selected.season,
                            selected.episode
                        )
                    } else {
                        // The stream id is this episode's
                        // progress-row identity, so the
                        // cleanup matches even if the
                        // numbers disagree with the source.
                        viewModel.markEpisodeWatched(
                            selected.season,
                            selected.episode,
                            selected.streamId
                        )
                    }
                    onHandFocusBack()
                }
            )

            if (target.episode > 1) {
                add(
                    PosterContextAction(
                        label = if (isEpisodeWatched) {
                            stringResource(R.string.detail_mark_previous_as_unwatched)
                        } else {
                            stringResource(R.string.detail_mark_previous_as_watched)
                        }
                    ) {
                        val selected = target
                        onClose()
                        onMarkAction()
                        if (isEpisodeWatched) {
                            viewModel.markPreviousUnwatched(
                                selected.season,
                                selected.episode
                            )
                        } else {
                            viewModel.markPreviousWatched(
                                selected.season,
                                selected.episode
                            )
                        }
                        onHandFocusBack()
                    }
                )
            }

            add(
                PosterContextAction(
                    label = if (isSeasonWatched) {
                        stringResource(R.string.detail_mark_season_as_unwatched)
                    } else {
                        stringResource(R.string.detail_mark_season_as_watched)
                    }
                ) {
                    val selected = target
                    onClose()
                    onMarkAction()
                    if (isSeasonWatched) {
                        viewModel.markSeasonUnwatched(
                            selected.season,
                            selected.seasonEpisodeNumbers
                        )
                    } else {
                        viewModel.markSeasonWatched(
                            selected.season,
                            selected.seasonEpisodeNumbers
                        )
                    }
                    onHandFocusBack()
                }
            )

            add(
                PosterContextAction(
                    label = if (wholeSeriesWatched) {
                        stringResource(R.string.detail_mark_entire_series_as_unwatched)
                    } else {
                        stringResource(R.string.detail_mark_entire_series_as_watched)
                    },
                    description = if (wholeSeriesWatched) {
                        stringResource(R.string.detail_clear_every_season_on_this_device_and)
                    } else {
                        stringResource(R.string.detail_every_season_at_once_not_just_this)
                    }
                ) {
                    onClose()
                    onMarkAction()
                    if (wholeSeriesWatched) {
                        viewModel.markSeriesUnwatched()
                    } else {
                        viewModel.markSeriesWatched(
                            wholeSeriesEpisodeNumbers
                        )
                    }
                    onHandFocusBack()
                }
            )

            add(
                PosterContextAction(
                    label = stringResource(R.string.episode_rate_title),
                    description = currentEpisodeRating?.let {
                        stringResource(
                            R.string.detail_rating_rated,
                            EpisodeRatingStore.formatRating(it)
                        )
                    } ?: stringResource(R.string.rating_caption_none)
                ) {
                    showEpisodeRate = true
                }
            )

            add(
                PosterContextAction(
                    label = stringResource(R.string.season_rate_title),
                    description = currentSeasonRating?.let {
                        stringResource(
                            R.string.detail_rating_rated,
                            EpisodeRatingStore.formatRating(it)
                        )
                    } ?: stringResource(R.string.rating_caption_none)
                ) {
                    showSeasonRate = true
                }
            )

            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.PLAY_FROM_BEGINNING,
                    label = stringResource(R.string.detail_play_from_beginning),
                    description =
                        stringResource(R.string.detail_start_this_episode_over_from_the_beginning)
                ) {
                    val selected = target
                    onClose()

                    val epSuffix =
                        selected.episodeTitle?.let {
                            " • $it"
                        } ?: ""

                    // The same target the row below plays, with the
                    // one difference that matters: position 0, plus
                    // the flag that stops the player falling back to
                    // the saved watch history.
                    onNavigateStreams(
                        StreamsTarget(
                            contentType = "series",
                            streamId =
                                selected.streamId,
                            title =
                                kbResources.getString(
                                    R.string.app_series_episode_title,
                                    displayName,
                                    selected.season,
                                    selected.episode
                                ) + epSuffix,
                            displayName =
                                displayName,
                            season =
                                selected.season,
                            episode =
                                selected.episode,
                            resumePositionMs = 0L,
                            startFromBeginning = true,
                            totalEpisodesInSeason = airedEpisodesInSeason,
                            runtimeMinutes =
                                selected.runtimeMinutes
                                    ?.takeIf {
                                        it > 0
                                    },
                            year = year
                        ),
                        id,
                        type,
                        poster,
                        backdropUrl,
                        clearLogoUrl,
                        selected.overview
                            ?: description,
                        cast
                    )
                }
            )

            add(
                PosterContextAction(
                    menuId = PosterMenuActionId.PLAY_MANUALLY,
                    label = stringResource(R.string.detail_play_manually)
                ) {
                    val selected = target
                    onClose()
                    // Same rule as the episode card's click: resume
                    // from whatever the progress bar showed for this
                    // episode, not just the newest resume row.
                    val resumeRow =
                        inProgressByStreamId[selected.streamId]
                            ?: resumeInfo
                                ?.takeIf {
                                    it.episodeStreamId ==
                                        selected.streamId
                                }

                    val epSuffix =
                        selected.episodeTitle?.let {
                            " • $it"
                        } ?: ""

                    // Named apart from this screen's own
                    // `playTarget`: this one is a single
                    // episode row's id, already rooted by the
                    // season listing, and never the target the
                    // Play button paints.
                    val episodePlayTarget =
                        StreamsTarget(
                            contentType = "series",
                            streamId =
                                selected.streamId,
                            title =
                                kbResources.getString(
                                    R.string.app_series_episode_title,
                                    displayName,
                                    selected.season,
                                    selected.episode
                                ) + epSuffix,
                            displayName =
                                displayName,
                            season =
                                selected.season,
                            episode =
                                selected.episode,
                            resumePositionMs =
                                resumeRow
                                    ?.positionMs
                                    ?: 0L,
                            totalEpisodesInSeason = airedEpisodesInSeason,
                            runtimeMinutes =
                                resumeRow
                                    ?.durationMs
                                    ?.div(60_000L)
                                    ?.toInt()
                                    ?.takeIf {
                                        it > 0
                                    }
                                    ?: selected.runtimeMinutes
                                        ?.takeIf {
                                            it > 0
                                        },
                            year = year
                        )

                    com.kennyb1201.kbstream.ui.components.ManualSourceSelection.request(
                        "series:${selected.streamId}"
                    )
                    onNavigateStreams(
                        episodePlayTarget,
                        id,
                        type,
                        poster,
                        backdropUrl,
                        clearLogoUrl,
                        selected.overview
                            ?: description,
                        cast
                    )
                }
            )
        }

    // Spoiler-free: the card that opened this menu draws an
    // unstarted episode without its own name, and the heading has
    // to agree - a heading carrying the real name is the same
    // reveal, with the screen reader announcing it on top. The
    // name stays on the target for the stream picker's label,
    // which is built only after the viewer chose to play it.
    val hidesEpisodeMenuTitle = SpoilerFree.hidesIdentity(
        enabled = spoilerFreeEnabled,
        watched = isEpisodeWatched,
        started = inProgressByStreamId[target.streamId] != null ||
            resumeInfo?.episodeStreamId == target.streamId
    )
    PosterContextMenu(
        title = if (hidesEpisodeMenuTitle) {
            SpoilerFree.episodeLabel(
                hidden = true,
                episodeNumber = target.episode,
                realTitle = null
            )
        } else {
            target.episodeTitle
                ?.ifBlank { null }
                ?: stringResource(
                    R.string.ratings_grid_episode_fallback,
                    target.episode
                )
        },
        subtitle = stringResource(
            R.string.detail_season_episode_padded,
            target.season.toString().padStart(2, '0'),
            target.episode.toString().padStart(2, '0')
        ),
        actions = menuActions,
        onDismiss = {
            onDismiss()
        }
    )

    if (showEpisodeRate) {
        HalfStarRatingDialog(
            title = stringResource(R.string.episode_rate_title),
            subtitle = stringResource(
                R.string.detail_season_episode_padded,
                target.season.toString().padStart(2, '0'),
                target.episode.toString().padStart(2, '0')
            ),
            current = currentEpisodeRating,
            kidsLocalOnly = kidsLocalOnly,
            onPick = { value ->
                val stored = EpisodeRatingStore.setRating(
                    context = context,
                    mediaType = type,
                    ids = ratingIds,
                    title = displayName,
                    year = year,
                    season = target.season,
                    episode = target.episode,
                    rating = value
                )
                showEpisodeRate = false
                ratingRevision++
                reportRating(stored, value)
                onClose()
                onHandFocusBack()
            },
            onRemove = {
                val stored = EpisodeRatingStore.setRating(
                    context = context,
                    mediaType = type,
                    ids = ratingIds,
                    title = displayName,
                    year = year,
                    season = target.season,
                    episode = target.episode,
                    rating = null
                )
                showEpisodeRate = false
                ratingRevision++
                reportRating(stored, null)
                onClose()
                onHandFocusBack()
            },
            onCancel = { showEpisodeRate = false }
        )
    }

    if (showSeasonRate) {
        HalfStarRatingDialog(
            title = stringResource(R.string.season_rate_title),
            subtitle = stringResource(R.string.ratings_grid_season, target.season),
            current = currentSeasonRating,
            kidsLocalOnly = kidsLocalOnly,
            onPick = { value ->
                val stored = EpisodeRatingStore.setRating(
                    context = context,
                    mediaType = type,
                    ids = ratingIds,
                    title = displayName,
                    year = year,
                    season = target.season,
                    episode = null,
                    rating = value
                )
                showSeasonRate = false
                ratingRevision++
                reportRating(stored, value)
                onClose()
                onHandFocusBack()
            },
            onRemove = {
                val stored = EpisodeRatingStore.setRating(
                    context = context,
                    mediaType = type,
                    ids = ratingIds,
                    title = displayName,
                    year = year,
                    season = target.season,
                    episode = null,
                    rating = null
                )
                showSeasonRate = false
                ratingRevision++
                reportRating(stored, null)
                onClose()
                onHandFocusBack()
            },
            onCancel = { showSeasonRate = false }
        )
    }
}
