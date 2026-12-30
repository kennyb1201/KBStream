package com.kennyb1201.kbstream.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.history.TopShow
import com.kennyb1201.kbstream.data.history.ViewingStats
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.touch.mobileScrollbar
import com.kennyb1201.kbstream.ui.settings.StatsViewModel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.kbPillPanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.MobileTheme

/*
 * Viewing stats, for a finger.
 *
 * Same [StatsViewModel], same numbers, same wording: the phone only changes the
 * layout. The TV screen puts four headline plates in one row because a
 * television is wide; a 411dp phone turns that row into two rows of two, so
 * "Finished runtime" is never squeezed to two characters. Nothing here is
 * pressable except BACK - a headline number is read, and the TV page's
 * non-focusable plates are matched by plain plates (no tap target that answers
 * with nothing).
 *
 * The table still says "finished", never "time watched", for the reason the TV
 * screen documents: one history row per episode is overwritten in place, so a
 * rewatch is not recoverable.
 *
 * The one control besides the back arrow is RETRY, and it only exists in the
 * failure state (see below), where the screen used to have nothing to offer at
 * all.
 */

@Composable
fun StatsScreenMobile(
    onBack: () -> Unit,
    viewModel: StatsViewModel = hiltViewModel()
) {
    BackHandler(onBack = onBack)

    val state by viewModel.state.collectAsStateWithLifecycle()

    // A fresh read on entry, and again whenever the active profile changes -
    // the same trigger the TV page runs, for the same reason: the view model is
    // activity-scoped, so without it the numbers froze at the one load this
    // process made and a profile switch showed the previous profile's figures
    // under the "this profile's history" subtitle (stats C1).
    val activeProfileId = ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value?.id
    LaunchedEffect(activeProfileId) { viewModel.load() }

    MobileTheme {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .background(KBVoid)
                .mobileScrollbar(listState)
        ) {
            item(key = "header") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MobileBackButton(onBack = onBack)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.stats_viewing_title),
                            color = KBAccentText,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = stringResource(R.string.stats_finished_subtitle),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            val error = state.error
            if (state.loading) {
                item(key = "loading") {
                    KBStatusMessage(
                        message = stringResource(R.string.stats_reading_history),
                        loading = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            } else if (error != null) {
                // The read threw. Before this branch the page sat on "Reading
                // history…" forever with nothing but the back arrow to press
                // (stats C6).
                item(key = "error") {
                    KBStatusMessage(
                        message = error,
                        onRetry = { viewModel.load() },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            } else {
                // ── Headline numbers ─────────────────────────────────────
                // Two rows of two rather than one row of four: the TV's four
                // equal plates would leave each value about 80dp wide on a
                // phone, which fits a count but not the runtime string.
                item(key = "tiles") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTileMobile(
                                label = stringResource(R.string.stats_titles_finished),
                                value = state.finishedTitles.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            StatTileMobile(
                                label = stringResource(R.string.stats_episodes_finished),
                                value = state.finishedEpisodes.toString(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTileMobile(
                                label = stringResource(R.string.stats_movies_finished),
                                value = state.finishedMovies.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            StatTileMobile(
                                label = stringResource(R.string.stats_finished_runtime),
                                value = ViewingStats.formatFinishedRuntime(state.finishedRuntimeMs),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Only when there is one: "0 day streak" on a fresh profile
                // was a figure about nothing watched, under tiles already
                // saying 0 (stats I1).
                if (state.streakDays > 0) {
                    item(key = "streak") {
                        StreakBadgeMobile(state.streakDays)
                    }
                }

                item(key = "top_shows_header") {
                    // "Titles", not "shows": movies are finished titles and
                    // rank here (stats C2).
                    Text(
                        text = stringResource(R.string.stats_top_titles),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                    )
                }

                if (state.topShows.isEmpty()) {
                    item(key = "top_shows_empty") {
                        KBStatusMessage(
                            message = stringResource(R.string.stats_nothing_finished),
                            icon = KB_STATUS_ICON_EMPTY,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    }
                } else {
                    items(state.topShows, key = { it.parentId }) { show ->
                        TopShowRowMobile(show)
                    }
                }
            }
        }
    }
}

/** One headline number: a plain plate, because a number is read, not pressed. */
@Composable
private fun StatTileMobile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .kbPillPanel(KBShapePanel)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = value,
            color = KBTextHi,
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1
        )
        Text(
            text = label,
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/**
 * The streak, said in words rather than an emoji, on the accent-tinted plate
 * the TV badge uses.
 */
@Composable
private fun StreakBadgeMobile(days: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(KBShapePill)
            .background(KBAccent.copy(alpha = 0.18f))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = if (days == 1) {
                stringResource(R.string.stats_day_streak_one)
            } else {
                stringResource(R.string.stats_day_streak_many, days)
            },
            color = KBAccentText,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** One ranked line: poster, name, finished runtime and what was finished. */
@Composable
private fun TopShowRowMobile(show: TopShow) {
    val context = LocalContext.current
    // Same labeling rule as the TV row: a movie that ranks here is a finished
    // movie, not "1 episode finished" (stats C2).
    val isMovie = show.type.equals("movie", ignoreCase = true)
    val status = when {
        show.done == 0 -> stringResource(R.string.stats_top_show_in_progress)
        isMovie -> stringResource(R.string.stats_top_show_movie_finished)
        show.done == 1 -> stringResource(R.string.stats_top_show_episode_one_finished)
        else -> stringResource(R.string.stats_top_show_episodes_finished, show.done)
    }
    val meta = stringResource(
        R.string.stats_top_show_meta,
        ViewingStats.formatFinishedRuntime(show.ms),
        status
    )
    val posterShape = posterEdgeShape()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .kbPillPanel(KBShapePanel)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .size(width = 54.dp, height = 81.dp)
                .clip(posterShape)
                .background(KBSurfaceRaised)
        ) {
            val poster = show.poster
            if (!poster.isNullOrBlank()) {
                AsyncImage(
                    model = remember(poster) {
                        ImageRequest.Builder(context)
                            .data(poster)
                            .crossfade(false)
                            // Batch E: small tile, dropped 8888+crossfade.
                            .allowRgb565(true)
                            .build()
                    },
                    contentDescription = show.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(posterShape)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = show.name,
                color = KBTextHi,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = meta,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}
