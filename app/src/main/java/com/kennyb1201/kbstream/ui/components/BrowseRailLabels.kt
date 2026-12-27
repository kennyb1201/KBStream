package com.kennyb1201.kbstream.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R

/**
 * Paints a Browse rail's canonical English title in the active UI language.
 * Unknown titles pass through unchanged (add-on catalog labels and the like).
 */
@Composable
internal fun localizedRailTitle(title: String): String = when (title) {
    "MOVIES · RECENT" -> stringResource(R.string.browse_rail_movies_recent)
    "MOVIES · POPULAR" -> stringResource(R.string.browse_rail_movies_popular)
    "MOVIES · TOP RATED" -> stringResource(R.string.browse_rail_movies_top_rated)
    "SERIES · RECENT" -> stringResource(R.string.browse_rail_series_recent)
    "SERIES · POPULAR" -> stringResource(R.string.browse_rail_series_popular)
    "SERIES · TOP RATED" -> stringResource(R.string.browse_rail_series_top_rated)
    "ACTION · DRAMA" -> stringResource(R.string.browse_rail_action_drama)
    "ORIGINALS · SERIES · RECENT" -> stringResource(R.string.browse_rail_originals_series_recent)
    "ORIGINALS · SERIES · POPULAR" -> stringResource(R.string.browse_rail_originals_series_popular)
    "ORIGINALS · SERIES · TOP RATED" -> stringResource(R.string.browse_rail_originals_series_top_rated)
    "ORIGINALS · MOVIES · RECENT" -> stringResource(R.string.browse_rail_originals_movies_recent)
    "ORIGINALS · MOVIES · POPULAR" -> stringResource(R.string.browse_rail_originals_movies_popular)
    "ORIGINALS · MOVIES · TOP RATED" -> stringResource(R.string.browse_rail_originals_movies_top_rated)
    else -> title
}
