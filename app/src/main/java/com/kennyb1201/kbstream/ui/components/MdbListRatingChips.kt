package com.kennyb1201.kbstream.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.mdblist.MdbListRatings
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * One rating source: the value MDBList returned, its brand mark and color.
 *
 * The chips identify the source by its mark rather than a spelled-out name -
 * seven labelled chips make a row too wide to read at a glance - so the values
 * are what the eye lands on. The full [name] stays as the icon's content
 * description for TalkBack.
 */
internal data class RatingChipSource(
    val name: String,
    val value: String,
    @DrawableRes val icon: Int,
    val tint: Color,
    // G4: display text carries its scale denominator / Letterboxd stars while
    // [value] stays the raw source figure existing callers pin.
    val displayValue: String = value,
    // G4: TMDB fallback's vote count, painted beside the figure.
    val voteCount: Int? = null
)

/** G4: a chip below this many votes is suppressed instead of reading like a firm score. */
internal const val RATING_CHIP_MIN_VOTES = 25

// Brand colors. MDBList's own badges are color-coded per source, so the
// icon carries the recognition and the value stays the accent-colored number.
// MyAnimeList is lifted from its #2E51A2, which is nearly invisible on the
// dark chip surface; the rest are the brands' own colors.
// The brand's own yellow. Shared rather than retyped: the detail screen's IMDb
// rating chip paints the same plate, and the two had drifted into two
// literals of the same value in two files (see DetailScreen).
internal val KBImdbTint = Color(0xFFF5C518)
private val RottenTomatoesTint = Color(0xFFFA320A)

/**
 * TMDB's own cyan, shared like [KBImdbTint] above.
 *
 * The episode rating plate paints it (spec audit 2026-11-18, Detail H1): the
 * number on an episode card is TMDB's `vote_average`, not an IMDb score, so the
 * plate has to say TMDB - in TMDB's colour, the same way the title-level IMDb
 * chip is yellow because it IS IMDb.
 */
internal val TmdbTint = Color(0xFF01B4E4)
private val MetacriticTint = Color(0xFFFFCC34)
private val TraktTint = Color(0xFFED1C24)
private val LetterboxdTint = Color(0xFF00E054)
/**
 * MyAnimeList's own blue, lifted from #2E51A2 so it reads on the dark chip
 * surface. Shared like [KBImdbTint] above because the Detail screen's episode
 * card paints the same plate for a per-episode MAL score.
 */
internal val MyAnimeListTint = Color(0xFF4E7BF0)

/**
 * The rating sources present on a title, in MDBList's own order, each with its
 * brand mark and color.
 *
 * [tmdbFallback] is TMDB's own vote_average, used ONLY when MDBList sent no
 * TMDB figure - which is every title when no MDBList key is set. A title whose
 * catalog and trackers sent no rating at all still shows its audience score
 * instead of an empty row.
 */
/** G4: scale denominator + Letterboxd native stars, in the app number locale. */
internal fun ratingChipDisplayValue(
    name: String,
    rawValue: String,
    locale: java.util.Locale = AppLanguage.currentDisplayLocale()
): String {
    val raw = rawValue.trim()
    if (raw.isEmpty()) return raw
    if (name.equals("Letterboxd", ignoreCase = true)) {
        if (raw.startsWith("★")) return raw
        val pct = raw.removeSuffix("%").trim().replace(',', '.').toDoubleOrNull()
        if (pct != null) {
            val stars = String.format(locale, "%.1f", pct / 20.0)
            return "★ $stars/5"
        }
        val stars = raw.replace(',', '.').toDoubleOrNull()
        if (stars != null) {
            return "★ ${String.format(locale, "%.1f", stars)}/5"
        }
        return raw
    }
    if (raw.contains('%') || raw.contains('/')) return raw
    val number = raw.replace(',', '.').toDoubleOrNull() ?: return raw
    return "${String.format(locale, "%.1f", number)}/10"
}

/** G4: locale-formatted vote count beside the figure. */
internal fun formatRatingVoteCount(
    votes: Int,
    locale: java.util.Locale = AppLanguage.currentDisplayLocale()
): String = java.text.NumberFormat.getIntegerInstance(locale).format(votes.toLong())

internal fun mdbListRatingSources(
    ratings: MdbListRatings?,
    tmdbFallback: Double? = null,
    /** G4: vote floor for the TMDB fallback; null keeps the fallback uncounted. */
    voteCount: Int? = null
): List<RatingChipSource> {
    fun source(
        name: String,
        value: String,
        @DrawableRes icon: Int,
        tint: Color,
        votes: Int? = null
    ): RatingChipSource = RatingChipSource(
        name = name,
        value = value,
        icon = icon,
        tint = tint,
        displayValue = ratingChipDisplayValue(name, value),
        voteCount = votes
    )
    val fallbackAllowed = tmdbFallback != null && tmdbFallback > 0.0 &&
        (voteCount == null || voteCount >= RATING_CHIP_MIN_VOTES)
    val fallbackText = if (fallbackAllowed) {
        String.format(AppLanguage.currentDisplayLocale(), "%.1f", tmdbFallback)
    } else {
        null
    }
    fun votesFor(name: String): Int? = ratings?.votes?.get(name)
    fun allowedByFloor(name: String): Boolean {
        val votes = votesFor(name) ?: return true
        return votes >= RATING_CHIP_MIN_VOTES
    }
    return listOfNotNull(
        ratings?.imdb?.takeIf { allowedByFloor("IMDb") }?.let {
            source("IMDb", it, R.drawable.ic_rating_imdb, KBImdbTint, votesFor("IMDb"))
        },
        ratings?.rottenTomatoes?.takeIf { allowedByFloor("Rotten Tomatoes") }?.let {
            source(
                "Rotten Tomatoes",
                it,
                R.drawable.ic_rating_rt,
                RottenTomatoesTint,
                votesFor("Rotten Tomatoes")
            )
        },
        (ratings?.tmdb?.takeIf { allowedByFloor("TMDB") } ?: fallbackText)?.let {
            source(
                "TMDB",
                it,
                R.drawable.ic_rating_tmdb,
                TmdbTint,
                votes = if (ratings?.tmdb == null) voteCount else votesFor("TMDB")
            )
        },
        ratings?.metacritic?.takeIf { allowedByFloor("Metacritic") }?.let {
            source(
                "Metacritic",
                it,
                R.drawable.ic_rating_metacritic,
                MetacriticTint,
                votesFor("Metacritic")
            )
        },
        ratings?.trakt?.takeIf { allowedByFloor("Trakt") }?.let {
            source("Trakt", it, R.drawable.ic_rating_trakt, TraktTint, votesFor("Trakt"))
        },
        ratings?.letterboxd?.takeIf { allowedByFloor("Letterboxd") }?.let {
            source(
                "Letterboxd",
                it,
                R.drawable.ic_rating_letterboxd,
                LetterboxdTint,
                votesFor("Letterboxd")
            )
        },
        ratings?.myAnimeList?.takeIf { allowedByFloor("MyAnimeList") }?.let {
            source(
                "MyAnimeList",
                it,
                R.drawable.ic_rating_mal,
                MyAnimeListTint,
                votesFor("MyAnimeList")
            )
        }
    )
}

/**
 * How many sources the phone's rating strip shows. Four is what a 360dp screen
 * holds on one line (IMDb, Rotten Tomatoes, TMDB, Metacritic), which is the
 * whole point of the subset: the strip is a glance, not a scoreboard.
 */
internal const val MOBILE_RATING_SOURCE_LIMIT = 4

/**
 * The phone's share of [mdbListRatingSources]: the best-known brands only.
 *
 * That list's order IS the popularity ranking - IMDb, Rotten Tomatoes, TMDB and
 * Metacritic first, then Trakt, Letterboxd and MyAnimeList - so taking the head
 * of it is "the ratings people look for" without a second table to keep in
 * step. A source that sent nothing is simply absent from the list, so the next
 * one takes its place instead of leaving a hole: a title with no Rotten
 * Tomatoes score shows IMDb, TMDB, Metacritic and Trakt.
 *
 * The TV page keeps drawing all seven (it has the width for them); only the
 * phone is trimmed, and it trims here rather than at the call site so the two
 * surfaces cannot disagree about which four those are.
 */
internal fun mobileRatingSources(
    sources: List<RatingChipSource>,
    limit: Int = MOBILE_RATING_SOURCE_LIMIT,
    /** G4: anime phone strips keep MAL in the head four. */
    preferAnime: Boolean = false
): List<RatingChipSource> {
    val ordered = if (preferAnime) {
        val mal = sources.filter { it.name.equals("MyAnimeList", ignoreCase = true) }
        mal + sources.filterNot { it.name.equals("MyAnimeList", ignoreCase = true) }
    } else {
        sources
    }
    return ordered.take(limit.coerceAtLeast(0))
}

/**
 * The source marks as a wrapping row of chips, used by the detail page's
 * RATINGS strip.
 *
 * The chips WRAP (FlowRow) rather than sitting in one long row, and they are
 * plain boxes: a Box can never take focus, so D-pad navigation walks straight
 * past the strip instead of stopping on seven pieces of read-only data.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MdbListRatingChips(
    sources: List<RatingChipSource>,
    modifier: Modifier = Modifier,
    /** TVDB renders as a peer chip inside the same FlowRow (W3). */
    tvdbScore: Double? = null,
    /** Phone keeps its smaller footprint; TV keeps the full chip. */
    compact: Boolean = false
) {
    val hasTvdb = tvdbScore != null && tvdbScore > 0.0 && tvdbScore <= 10.0
    if (sources.isEmpty() && !hasTvdb) return

    val content: @Composable () -> Unit = {
        sources.forEach { source ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(KBShapePill)
                    .background(KBPillSurface)
                    .border(1.dp, KBHairline, KBShapePill)
                    .padding(
                        horizontal = if (compact) 10.dp else 12.dp,
                        vertical = if (compact) 6.dp else 9.dp
                    )
            ) {
                Icon(
                    painter = painterResource(id = source.icon),
                    contentDescription = stringResource(R.string.app_1_value_rating, source.name),
                    tint = source.tint,
                    modifier = Modifier.size(if (compact) 16.dp else 20.dp)
                )
                Spacer(modifier = Modifier.width(if (compact) 6.dp else 8.dp))
                Text(
                    text = source.displayValue,
                    color = KBAccentText,
                    style = if (compact) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = FontWeight.SemiBold
                )
                source.voteCount?.let { votes ->
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            R.string.ratings_votes_count,
                            formatRatingVoteCount(votes)
                        ),
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
        if (hasTvdb) {
            com.kennyb1201.kbstream.ui.detail.TvdbScoreChip(
                score = tvdbScore,
                compact = compact
            )
        }
    }

    // G4: the phone strip is one scrolling line (no wrap onto a second row);
    // TV keeps the FlowRow it has room for.
    if (compact) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier.horizontalScroll(rememberScrollState())
        ) {
            content()
        }
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier
        ) {
            content()
        }
    }
}
