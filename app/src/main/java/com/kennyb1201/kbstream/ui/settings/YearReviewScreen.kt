package com.kennyb1201.kbstream.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.history.YearReview
import com.kennyb1201.kbstream.data.history.YearTitle
import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBStatusMessage
import com.kennyb1201.kbstream.ui.components.KB_STATUS_ICON_EMPTY
import com.kennyb1201.kbstream.ui.components.KBPageTitle
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.TouchChoiceChip
import com.kennyb1201.kbstream.ui.mobile.MobileBackButton
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBPlateSurface
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

/**
 * The Year in review screen (spec 2026-11-13, F1), one layout for TV and phone.
 *
 * One layout rather than the two-file pattern the Library and Stats pages use:
 * everything here is a short, read-only column of figures, and a second copy
 * would be a second place for the approximation wording to drift from the number
 * it qualifies.
 *
 * What it is NOT is two identical experiences, and this comment used to claim it
 * was ("the only form-factor difference is padding"). A D-pad scrolls the same
 * LazyColumn a finger does, but a TV CONTROL is not a phone control: the shared
 * [com.kennyb1201.kbstream.ui.components.KBButton] and the tv `Surface` chips are focus surfaces, activated by the
 * remote's Select key. On a phone they were inert - the buttons did nothing while
 * the page scrolled and system back worked, which is exactly the report this page
 * answered (spec 2026-11-16). So the layout, the copy and every action stay
 * shared, and each interactive element branches to its touch twin, the same way
 * the header's arrow does.
 *
 * The year comes from the route when one was picked (the Home card / Settings),
 * and the screen's own picker then owns it. Both entry points exist by design:
 * the Home card is seasonal, and a review must stay reachable in June.
 */
@Composable
fun YearReviewScreen(
    onBack: () -> Unit,
    year: Int? = null,
    // Built by the graph (spec 2026-11-22, item 3, F1): the screen names the
    // type, not the constructor, and the activity is the entry point.
    viewModel: YearReviewViewModel = hiltViewModel()
) {
    // A phone composes under the phone's theme, like every other mobile surface.
    // This page is shared, so it was the one screen reaching a phone with only
    // the TELEVISION theme around it - which its material3 controls (the header
    // arrow, and now the touch twins below) would have read the platform's
    // default typography and colours from, not the brand's.
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        com.kennyb1201.kbstream.ui.theme.MobileTheme {
            YearReviewContent(onBack = onBack, year = year, viewModel = viewModel)
        }
        return
    }
    YearReviewContent(onBack = onBack, year = year, viewModel = viewModel)
}

@Composable
private fun YearReviewContent(
    onBack: () -> Unit,
    year: Int?,
    viewModel: YearReviewViewModel
) {
    BackHandler(onBack = onBack)

    val state by viewModel.state.collectAsStateWithLifecycle()
    val activeProfileId = ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value?.id
    val context = LocalContext.current
    val shareScope = rememberCoroutineScope()

    // A fresh read on entry, on a new year and whenever the active profile
    // changes: a kids profile must never inherit the previous profile's year.
    LaunchedEffect(activeProfileId, year) { viewModel.load(year) }

    val edge = if (com.kennyb1201.kbstream.FormFactor.isTv) 28.dp else 16.dp
    val review = state.review

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KBVoid)
            .padding(horizontal = edge, vertical = if (com.kennyb1201.kbstream.FormFactor.isTv) 20.dp else 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Phone: the shared arrow, never the word (spec 2026-11-16). This
            // screen is one layout for both form factors, so the header branches
            // where the padding already does - the same `onBack` either way, so
            // the arrow and the text button take one path (and the same one
            // BackHandler does).
            //
            // TV keeps the text button: it is the D-pad-focusable affordance
            // there, and a television has no touch back arrow.
            if (com.kennyb1201.kbstream.FormFactor.isTv) {
                KBButton(label = stringResource(R.string.action_back), onClick = onBack)
            } else {
                MobileBackButton(onBack = onBack)
            }
            KBPageTitle(text = stringResource(R.string.year_review_title, state.year))
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.year_review_subtitle),
            color = KBTextLo,
            style = MaterialTheme.typography.bodyMedium
        )

        // ── The year picker ──────────────────────────────────────────────
        // Only the years this profile has something in, plus this year - a
        // picker of every year since the app existed would be a list of empty
        // states.
        if (state.years.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            // The picker's own room at both ends, taken inside the row's clip
            // and cancelled by the offset so the chips still line up with the
            // header: a focused year chip otherwise landed flush and its glow
            // was sheared along the row's edge (see [RailRow]).
            RailRow(
                contentPadding = PaddingValues(horizontal = KBFocusChipInset),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.offset(x = -KBFocusChipInset)
            ) {
                items(state.years, key = { it }) { candidate ->
                    YearChip(
                        year = candidate,
                        selected = candidate == state.year,
                        onClick = { viewModel.load(candidate) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        when {
            state.loading -> {
                KBStatusMessage(
                    message = stringResource(R.string.stats_reading_history),
                    loading = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                )
            }

            state.error != null -> {
                KBStatusMessage(
                    message = state.error.orEmpty(),
                    onRetry = { viewModel.load(state.year) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                )
            }

            review == null -> {
                // Nothing to draw and nothing failed: only possible between a
                // profile switch and its read landing.
                KBStatusMessage(
                    message = stringResource(R.string.stats_reading_history),
                    loading = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                )
            }

            review.empty -> {
                EmptyYearReview(state.year)
            }

            else -> {
                ReviewBody(
                    review = review,
                    onShare = {
                        shareScope.launch {
                            YearReviewShareCard.share(
                                context = context,
                                review = review,
                                hoursLabel = hoursLabel(review.approxRuntimeMs, context),
                                accentArgb = KBAccent.toArgb()
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ReviewBody(
    review: YearReview,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        item(key = "hours") {
            Surface(
                shape = KBShapePanel,
                colors = SurfaceDefaults.colors(containerColor = KBPlateSurface),
                border = Border(border = BorderStroke(1.dp, KBHairline), shape = KBShapePanel),
                modifier = Modifier.focusable()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        // The mark and the word "approximate" are not decoration:
                        // one history row per title means a rewatch or a scrub
                        // overwrites the previous value, so this is the runtime of
                        // what was finished (plus what was left part-way), never a
                        // stopwatch.
                        text = stringResource(
                            R.string.year_review_watched_approximate,
                            hoursLabel(review.approxRuntimeMs, context)
                        ),
                        color = KBTextHi,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.year_review_approximate_reason),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item(key = "counts") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ReviewTile(
                    stringResource(R.string.year_review_tile_episodes),
                    review.episodesFinished.toString(),
                    Modifier.weight(1f)
                )
                ReviewTile(
                    stringResource(R.string.year_review_tile_movies),
                    review.moviesFinished.toString(),
                    Modifier.weight(1f)
                )
                ReviewTile(
                    stringResource(R.string.year_review_tile_shows),
                    review.showsFinished.toString(),
                    Modifier.weight(1f)
                )
            }
        }

        item(key = "days") {
            val busiest = review.busiestDay
            val busiestValue = if (busiest != null) {
                stringResource(
                    R.string.year_review_dot_join,
                    busiest.date.format(DateTimeFormatter.ofPattern("MMM d")),
                    hoursLabel(busiest.runtimeMs, context)
                )
            } else {
                stringResource(R.string.year_review_missing)
            }
            val streakValue = if (review.longestStreakDays > 0) {
                stringResource(R.string.year_review_days, review.longestStreakDays)
            } else {
                stringResource(R.string.year_review_missing)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ReviewTile(
                    stringResource(R.string.year_review_busiest_day),
                    busiestValue,
                    Modifier.weight(1f)
                )
                ReviewTile(
                    stringResource(R.string.year_review_longest_streak),
                    streakValue,
                    Modifier.weight(1f)
                )
            }
        }

        if (review.topShows.isNotEmpty()) {
            item(key = "topshows-header") {
                SectionHeader(stringResource(R.string.year_review_top_shows_header))
            }
            items(review.topShows, key = { "show:${it.parentId}" }) { show ->
                val suffix = if (show.episodes == 1) {
                    stringResource(R.string.year_review_episode_one)
                } else {
                    stringResource(R.string.year_review_episodes, show.episodes)
                }
                TitleRow(show = show, suffix = suffix)
            }
        }

        if (review.recentMovies.isNotEmpty()) {
            // "Most recent", never "most watched": a movie completes once, so
            // there is no count to rank by and the table has no play counter.
            item(key = "movies-header") {
                SectionHeader(stringResource(R.string.year_review_movies_header))
            }
            items(review.recentMovies, key = { "movie:${it.parentId}" }) { movie ->
                TitleRow(show = movie, suffix = "")
            }
        }

        if (review.firstFinished != null || review.lastFinished != null) {
            item(key = "endpoints") {
                val firstLabel = stringResource(R.string.year_review_first_finished)
                val lastLabel = stringResource(R.string.year_review_last_finished)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    review.firstFinished?.let { first ->
                        EndpointLine(firstLabel, first)
                    }
                    review.lastFinished?.let { last ->
                        EndpointLine(lastLabel, last)
                    }
                }
            }
        }

        item(key = "share") {
            ReviewAction(label = stringResource(R.string.year_review_share_button), onClick = onShare)
        }

        item(key = "note") {
            Text(
                text = stringResource(R.string.year_review_note),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun EmptyYearReview(year: Int) {
    // An honest empty state: a year with nothing in it is not an error, and it
    // must not be dressed up with the current year's numbers.
    KBStatusMessage(
        title = stringResource(R.string.year_review_empty_title, year),
        message = stringResource(R.string.year_review_empty_message),
        icon = KB_STATUS_ICON_EMPTY,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        color = KBAccentText,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun ReviewTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = KBShapePanel,
        colors = SurfaceDefaults.colors(containerColor = KBPlateSurface),
        border = Border(border = BorderStroke(1.dp, KBHairline), shape = KBShapePanel),
        modifier = modifier.focusable()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = label.uppercase(),
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                color = KBTextHi,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TitleRow(show: YearTitle, suffix: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(KBShapePanel)
            .background(KBPlateSurface, KBShapePanel)
            .border(1.dp, KBHairline, KBShapePanel)
            .focusable()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 66.dp)
                .clip(KBShapeSmall)
                .background(KBSurface)
        ) {
            AsyncImage(
                model = show.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            text = show.name,
            color = KBTextHi,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (suffix.isNotEmpty()) {
            Text(
                text = suffix,
                color = KBTextLo,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun EndpointLine(label: String, title: YearTitle) {
    val whenText = title.lastAtMs.takeIf { it > 0L }?.let { stamp ->
        runCatching {
            java.time.Instant.ofEpochMilli(stamp)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
                .format(DateTimeFormatter.ofPattern("MMM d"))
        }.getOrNull()
    }
    val base = stringResource(R.string.year_review_dot_join, label, title.name)
    val line = if (whenText != null) {
        stringResource(R.string.year_review_dot_join, base, whenText)
    } else {
        base
    }
    Text(
        text = line,
        color = KBTextLo,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * The two controls a finger cannot use on this screen, and why (spec 2026-11-16,
 * year in review buttons).
 *
 * This page is one layout for television and phone, and the two interactive
 * elements it used were the TELEVISION ones: [KBButton] (a `components.KBCard`,
 * i.e. a tv-material3 `Card(onClick)`) and a tv-material3 clickable `Surface`
 * for the year chips. Those are FOCUS surfaces - their activation arrives as the
 * remote's Select/Enter key, which is why the touch twin's own KDoc exists (see
 * `ui/components/touch/TouchCard.kt`). A finger produces no key event, so on a
 * phone the tap did nothing.
 *
 * That is exactly the reported asymmetry: the page scrolls (a drag is a pointer
 * gesture, not a key) and system back works (a platform event into the screen's
 * own `BackHandler`), while every on-screen control under the thumb was inert.
 * The phone Home was never a counter-example - it imports
 * `ui.components.touch.KBCard`, not this one.
 *
 * So each interactive element branches, the way the header arrow already does:
 * television keeps the focusable control unchanged, the phone gets the
 * touch-native twin of it. The layout, the copy and every action stay shared.
 */
@Composable
private fun ReviewAction(
    label: String,
    onClick: () -> Unit
) {
    if (com.kennyb1201.kbstream.FormFactor.isTv) {
        KBButton(label = label, onClick = onClick)
    } else {
        // Material 3 Button: a real tap target, ripple, 48dp minimum. Full
        // width on a phone, where these sit at the head of the action they name.
        TouchKBButton(label = label, modifier = Modifier.fillMaxWidth(), onClick = onClick)
    }
}

@Composable
private fun YearChip(year: Int, selected: Boolean, onClick: () -> Unit) {
    if (!com.kennyb1201.kbstream.FormFactor.isTv) {
        // The touch twin: the same selected / unselected plate and label colours,
        // on a chip that owns its tap.
        TouchChoiceChip(
            label = year.toString(),
            selected = selected,
            onClick = onClick
        )
        return
    }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = KBShapePill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) KBAccent.copy(alpha = 0.18f) else KBSurface
        )
    ) {
        Text(
            text = year.toString(),
            color = if (selected) KBAccentText else KBTextHi,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/** "≈ 214 hours" / "≈ 45 minutes" - the unit the review speaks in. */
internal fun hoursLabel(ms: Long, context: Context): String {
    val hours = ms / 3_600_000L
    if (hours > 0) {
        return if (hours == 1L) {
            context.getString(R.string.year_review_one_hour)
        } else {
            context.getString(R.string.year_review_hours, hours)
        }
    }
    val minutes = ms / 60_000L
    return if (minutes == 1L) {
        context.getString(R.string.year_review_one_minute)
    } else {
        context.getString(R.string.year_review_minutes, minutes)
    }
}
