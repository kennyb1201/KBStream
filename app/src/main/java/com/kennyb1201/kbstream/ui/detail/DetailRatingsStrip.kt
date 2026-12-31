package com.kennyb1201.kbstream.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.mdblist.MdbListRatings
import com.kennyb1201.kbstream.ui.components.MdbListRatingChips
import com.kennyb1201.kbstream.ui.components.mdbListRatingSources
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill

/**
 * MDBList's critic/audience ratings for one title (IMDb, Rotten Tomatoes,
 * TMDB, Metacritic, Trakt, Letterboxd, MyAnimeList).
 *
 * These used to render at the very BOTTOM of the detail page, inside the
 * REVIEWS section — below cast, network and production — so in practice they
 * were never seen even though they were fetched and correct. They now sit
 * directly under the overview, where the other title facts are.
 *
 * The chips themselves live in [MdbListRatingChips]; this wrapper adds only its
 * own padding. It used to draw a "RATINGS" label above them, and that label was
 * what pushed the chips and the fact cards so far down the page (spec
 * 2026-11-17, F1/F2): a header naming a row of self-describing chips is a line
 * the viewer pays for in vertical room, and the row under the overview is the
 * one place on this page where that room is scarcest. The shared
 * [mdbListRatingSources] list is the single source of truth, so the detail
 * strip and the Home hero (which folds the same sources into its metadata line
 * as compact tokens rather than chips) name and order the sources identically.
 * The strip is a pure function of its two arguments: no state, no view model.
 *
 * [tmdbFallback] is TMDB's own vote_average, and it is used ONLY when MDBList
 * sent no TMDB figure - which is every title when no MDBList key is set. The
 * detail screen deliberately keeps TMDB's score out of the meta add-on line,
 * where it would be labeled "IMDb x.x" (see DetailViewModel's meta build),
 * so the chip labeled TMDB is where it belongs: a title whose catalog and
 * trackers sent no rating at all still shows its audience score instead of an
 * empty row.
 *
 * [modifier] is the caller's, and the TV page uses it for the row's own focus
 * observer (see DetailScreen's season-row reveal).
 */
@Composable
internal fun MdbListRatingsStrip(
    ratings: MdbListRatings?,
    tmdbFallback: Double? = null,
    // F14 (spec 2026-12-14): TVDB's score is an ADDITIONAL Detail-only chip;
    // existing sources keep their order, and it is shown only when present.
    tvdbScore: Double? = null,
    // G4: TMDB fallback vote count (floor suppresses low-vote chips).
    voteCount: Int? = null,
    modifier: Modifier = Modifier
) {
    val sources = mdbListRatingSources(ratings, tmdbFallback, voteCount)
    if (sources.isEmpty() && tvdbScore == null) return

    Column(
        modifier = modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 4.dp)
    ) {
        // TVDB is a peer chip in the same FlowRow (W3), not an orphan below.
        MdbListRatingChips(
            sources = sources,
            tvdbScore = tvdbScore,
            modifier = Modifier.fillMaxWidth()
        )
        com.kennyb1201.kbstream.data.mdblist.ratingsCacheAgeDays(ratings?.fetchedAtMs)?.let { days ->
            Text(
                text = stringResource(R.string.ratings_cached_age, days),
                color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/**
 * F14: the TVDB score chip. Labelled "TVDB" on purpose: the spec asks for an
 * additional ratings source beside the existing ones, never a replacement or a
 * reorder. Shown on Detail only; the hero row keeps its existing sources.
 */
@Composable
internal fun TvdbScoreChip(
    score: Double,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (score <= 0.0 || score > 10.0) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        modifier = modifier
            .clip(KBShapePill)
            .background(KBPillSurface)
            .border(1.dp, KBHairline, KBShapePill)
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 6.dp else 9.dp
            )
    ) {
        Text(
            text = stringResource(R.string.ratings_source_tvdb),
            color = KBAccentText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = String.format(
                com.kennyb1201.kbstream.data.settings.AppLanguage.currentDisplayLocale(),
                "%.1f",
                score
            ),
            color = com.kennyb1201.kbstream.ui.theme.KBTextHi,
            style = if (compact) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.SemiBold
        )
    }
}
