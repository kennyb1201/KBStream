package com.kennyb1201.kbstream.ui.components.touch

import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.kbAnimateItem
import com.kennyb1201.kbstream.ui.components.kbCustomActions
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.spoiler.SpoilerFree
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import com.kennyb1201.kbstream.ui.components.EpisodeScoreSource
import com.kennyb1201.kbstream.ui.components.KBImdbTint
import com.kennyb1201.kbstream.ui.components.MyAnimeListTint
import com.kennyb1201.kbstream.ui.components.TmdbTint
import com.kennyb1201.kbstream.ui.components.episodeScorePlate
import com.kennyb1201.kbstream.ui.components.WatchedCheckBadge
import com.kennyb1201.kbstream.ui.components.formatRuntimeMinutes
import com.kennyb1201.kbstream.ui.components.posterBorderModifier
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The touch twin of the television's episode rail (`DetailScreen.kt`'s
 * `EpisodeCard`, drawn in a `LazyRow`), and of the card it is filled with.
 *
 * The phone's Detail page listed a season vertically and could not show it any
 * other way; this is the same season as the TV draws it, for a thumb. What is
 * NOT decided here is anything about an episode's state: watched, resume
 * progress, unaired/UNAVAILABLE and spoiler-free masking are all inputs,
 * computed by the screen from the same ViewModel flows the vertical row reads,
 * so the two layouts cannot disagree about an episode - only about the shape it
 * is drawn in. Nor is the tap decided here: [onClick] and [onLongClick] are the
 * callers' own handlers, the same pair the list row is given.
 *
 * The card is the television's own: a 260x170 frame with the caption over it,
 * on the TV's gradient, and the same bottom line of runtime and IMDb score.
 * The only phone adaptation is the size of the margins - 10dp, as on the TV -
 * so the still and the words stay legible at arm's length while the next card
 * peeks at the screen edge to say the rail scrolls.
 */
@Composable
fun KBEpisodeRailTouch(
    episodes: List<ResolvedEpisode>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(12.dp),
    key: (ResolvedEpisode) -> Any = { it.streamId },
    card: @Composable (ResolvedEpisode) -> Unit
) {
    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = horizontalArrangement
    ) {
        // A season switch replaces the whole rail. The arriving cards fade
        // where their slot is instead of the row cutting to a new set of
        // stills; the card itself is unchanged, this is only its cell.
        items(episodes, key = key) { episode ->
            Box(modifier = Modifier.then(kbAnimateItem())) {
                card(episode)
            }
        }
    }
}

/**
 * One episode in the touch rail, drawn like the television's card: the still,
 * a legibility gradient, the EPISODE badge and name over the frame, and a
 * bottom line carrying the runtime (`42m`, or `12m left` while part-watched),
 * the episode's IMDb score and its air date.
 *
 * [airDate] is the formatted label, not the raw TMDB/ISO stamp: the screen
 * formats it through `ui/detail/DetailScreen.kt`'s own rule, so the phone and
 * the TV cannot print one date two ways, and this shared card keeps no
 * dependency on a screen package.
 *
 * The still carries the marks the list row puts on its own thumbnail - the
 * EPISODE number, the watched tick and the resume progress - plus the
 * UNAVAILABLE badge on an episode that has not aired, which dims the frame the
 * way the television's card does. None of them is re-derived here.
 *
 * [hiddenTitle] is the caller's spoiler-free answer: when true the name is
 * never used (not in the label, not in the accessibility description) and the
 * synopsis is dropped, which is what the vertical row does with the same flag.
 * The score is suppressed on an unaired episode for the TV card's reason: a
 * future episode's vote average is a handful of early votes and reads as a real
 * rating beside the UNAVAILABLE mark.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KBEpisodeRailCardTouch(
    episode: ResolvedEpisode,
    hiddenTitle: Boolean,
    isWatched: Boolean,
    unavailable: Boolean,
    progress: Float?,
    airDate: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The fallback source's score for this episode, if TMDB has none. */
    imdbRating: Double? = null,
    /** MyAnimeList's score, where SeriesGraph has one (anime only). */
    malRating: Double? = null,
    onLongClick: (() -> Unit)? = null,
    semanticsActions: List<KBCustomAction> = emptyList()
) {
    val label = SpoilerFree.episodeLabel(
        hidden = hiddenTitle,
        episodeNumber = episode.episodeNumber,
        realTitle = episode.name
    )
    val runtime = episodeRuntimeLabel(episode.runtimeMinutes, progress)

    Box(
        modifier = modifier
            .width(EpisodeCardWidth)
            .height(EpisodeCardHeight)
            .clip(KBShapeCard)
            .background(KBSurface)
            .kbCustomActions(semanticsActions)
            // The viewer's poster border, on the still rather than only on the
            // page's posters: a rail of dark stills runs together exactly the
            // way a wall of dark posters does, and this card is artwork in the
            // same frame. Its own card shape, not the poster edge - an episode
            // still does not get squared off or pill-softened by a preference
            // about posters.
            .then(posterBorderModifier(KBShapeCard))
            // An unaired episode is still drawn (dimmed, with the UNAVAILABLE
            // badge) but it is not a press target: tapping it used to launch
            // source resolution for an episode that has not aired, which then
            // failed with a source error, and long-pressing it opened the menu
            // whose "Mark as Watched" wrote next week's episode into the
            // trackers. The television card has gated both gestures since that
            // source-error report; the touch twin had neither gate.
            .combinedClickable(
                onClick = { if (!unavailable) onClick() },
                onLongClick = if (unavailable) null else onLongClick
            )
    ) {
        AsyncImage(
            model = episode.thumbnail,
            // The caption over the frame names the episode; an announcement
            // from the image as well would read the title twice.
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // An unaired episode is dimmed, not only badged: the badge says
            // what the frame cannot.
            alpha = if (hiddenTitle) 0f else if (unavailable) 0.45f else 1f,
            modifier = Modifier.fillMaxSize()
        )

        // The television card's gradient: the frame survives at the top and
        // the words sit on a dark floor, which is what keeps a bright still
        // from swallowing the title.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            KBVoid.copy(alpha = 0.2f),
                            KBVoid.copy(alpha = 0.7f),
                            KBVoid.copy(alpha = 0.95f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                EpisodeNumberBadge(number = episode.episodeNumber)
                Text(
                    text = label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (!hiddenTitle) {
                    episode.overview?.takeIf { it.isNotBlank() }?.let { text ->
                        Text(
                            text = text,
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                runtime?.let { text ->
                    Text(
                        text = text,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                // MAL on an anime episode, TMDB's otherwise, SeriesGraph's
                // when TMDB has none - the same one plate the television card
                // draws, so the rail and the row read alike (2026-12-06).
                EpisodeScorePlate(
                    tmdbVote = episode.voteAverage,
                    imdbFallback = imdbRating,
                    malScore = malRating,
                    unavailable = unavailable
                )
                airDate?.takeIf { it.isNotBlank() }?.let { label ->
                    Text(
                        text = label,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }

        // The app's own watch marker, not a tick of this card's making: the
        // same disc, gold ring and glyph every poster tile draws (see
        // `WatchedCheckBadge`), so an episode read as a rail card says
        // "watched" in the one language the rest of the app uses. This used to
        // be a smaller, scrim-less check that matched nothing else.
        if (isWatched) {
            WatchedCheckBadge(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            )
        }

        if (unavailable) {
            Surface(
                shape = KBShapePill,
                color = KBTextLo.copy(alpha = 0.35f),
                contentColor = KBTextHi,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.episode_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }

        progress?.let { fraction ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(KBVoid.copy(alpha = 0.7f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(KBAccent)
                )
            }
        }
    }
}

/**
 * `42m`, or `12m left` while part-watched - the television episode card's own
 * runtime rule, shared so the list row and the rail cannot word it differently.
 *
 * Null when the episode has no runtime; the "left" form needs a fraction
 * strictly between 0 and 1, because a finished episode's total is the useful
 * number, not a zero-minute remainder.
 */
@Composable
fun episodeRuntimeLabel(runtimeMinutes: Int?, progress: Float?): String? {
    val runtime = runtimeMinutes?.takeIf { it > 0 } ?: return null
    val fraction = progress?.takeIf { it > 0f && it < 1f } ?: return formatRuntimeMinutes(runtime)
    val remaining = (runtime * (1f - fraction)).toInt().coerceAtLeast(1)
    return stringResource(R.string.episode_runtime_left, formatRuntimeMinutes(remaining))
}

/**
 * The TMDB chip and score the television's episode card shows (spec audit
 * 2026-11-18, Detail H1).
 *
 * It used to say IMDb in IMDb's yellow, which was wrong twice over: the value is
 * TMDB's `vote_average` for the episode (TmdbRepository's ResolvedEpisode), not
 * an IMDb score, and the codebase's own rule - see DetailViewModel's note that
 * TMDB's vote_average "is not an IMDb score" - forbids rendering it as one.
 * Title-level chips are genuine MDBList IMDb and stay yellow; an episode's number
 * is TMDB's, so the plate says TMDB in TMDB's cyan.
 *
 * One composable rather than a copy in each layout, so the phone cannot end up
 * with two ratings that look different for the same episode.
 */
@Composable
fun EpisodeRatingChip(
    rating: Double,
    modifier: Modifier = Modifier,
    /**
     * The plate's word. TMDB by default because that is the score the card has
     * always drawn; a fallback score says IMDB, and MyAnimeList's says MAL - the
     * plate names the source the number actually came from.
     */
    label: String? = null,
    tint: Color = TmdbTint
) {
    val ratingText = "%.1f".format(rating)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = KBShapePill,
            color = tint
        ) {
            Text(
                text = label ?: stringResource(R.string.ratings_source_tmdb),
                color = Color.Black,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
            )
        }
        Text(
            text = ratingText,
            color = KBTextHi,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/**
 * The one score an episode shows on the phone: MyAnimeList's on anime, else
 * TMDB's, else the fallback source's (2026-12-06).
 *
 * One composable for the row and the rail, so the two cannot disagree about
 * which score is drawn or which plate names it - [episodeScorePlate] decides
 * the first, [EpisodeRatingChip] paints it. It is ONE chip on purpose: the two
 * chips this replaced pushed the row's air date off the line on an anime
 * episode, and a card that states the date it goes out is worth more than a
 * second score of the same episode.
 */
@Composable
fun EpisodeScorePlate(
    tmdbVote: Double?,
    imdbFallback: Double?,
    malScore: Double?,
    unavailable: Boolean,
    modifier: Modifier = Modifier
) {
    if (unavailable) return
    episodeScorePlate(tmdbVote, imdbFallback, malScore)?.let { score ->
        EpisodeRatingChip(
            rating = score.value,
            label = score.label,
            tint = when (score.source) {
                EpisodeScoreSource.MAL -> MyAnimeListTint
                EpisodeScoreSource.TMDB -> TmdbTint
                EpisodeScoreSource.IMDB -> KBImdbTint
            },
            modifier = modifier
        )
    }
}

/** The `EPISODE n` chip the television's card carries over its frame. */
@Composable
private fun EpisodeNumberBadge(
    number: Int,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(KBVoid.copy(alpha = 0.75f), KBShapePill)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = stringResource(R.string.episode_number_badge, number),
            color = KBTextHi,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/**
 * The television card's frame: 260x170dp, the size its caption was laid out
 * for. A 16:9 still at this width is what the phone's rail already read as a
 * card, and the next episode still peeks at the edge of a 360dp screen - the
 * affordance that says the row scrolls sideways.
 */
private val EpisodeCardWidth = 260.dp
private val EpisodeCardHeight = 170.dp
