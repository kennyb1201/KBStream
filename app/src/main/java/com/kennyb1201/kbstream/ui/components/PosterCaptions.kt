package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * Caption block shown under a poster tile, gated by the global
 * "Poster Titles / Years / Star Ratings" toggles. Every screen renders its
 * captions through this so the toggles behave identically everywhere;
 * screens pass null for parts their data source doesn't have (e.g.
 * collection parts carry no rating).
 *
 * When every enabled part is blank, emits nothing so tiles keep a tight,
 * uniform look instead of reserving empty space.
 *
 * The title marquees while [focused] is true (see [kbFocusMarquee]). A tile that
 * passes a [role] (the actor filmography's character) folds it into the second
 * line and marquees that line too on focus, because a role name is as long as a
 * title and would otherwise truncate silently at ten feet.
 */
@Composable
fun PosterCaptions(
    title: String?,
    year: String? = null,
    rating: Double? = null,
    modifier: Modifier = Modifier,
    /** True while the tile this caption belongs to holds D-pad focus. */
    focused: Boolean = false,
    /**
     * The role this tile's credit carries (a character, on the actor
     * filmography). Sits on line 2 between the year and the rating; null on
     * every caller that has no role, which renders exactly as before.
     */
    role: String? = null
) {
    // The three toggles are SYNCED prefs, so the captions are keyed on the sync
    // revision: a part switched off on the other TV has to leave the tiles
    // already on screen, and a bare pref read could not do that - Compose
    // recomposes on observed state, and a SharedPreferences lookup is not state
    // (see [PrefsPayloadApplier.revision]).
    val context = LocalContext.current
    val syncedRevision = posterTileRevision()
    val showTitle = remember(syncedRevision) { AppPreferences.getPosterCaptionTitle(context) }
    val showYear = remember(syncedRevision) { AppPreferences.getPosterCaptionYear(context) }
    val showRating = remember(syncedRevision) { AppPreferences.getPosterCaptionRating(context) }

    val titleLine = title?.takeIf { showTitle && it.isNotBlank() }
    val yearLine = year?.takeIf { showYear && it.isNotBlank() }
    // Not gated by a Settings toggle: there is no "poster roles" switch, and a
    // role is the one thing that tells two credits of one title apart.
    val roleLine = role?.takeIf { it.isNotBlank() }
    val ratingLine = rating
        ?.takeIf { showRating && it > 0.0 }
        // Locale.US (audit B3): a comma-decimal locale rendered "7,5" on tiles
        // while the detail page and TMDB's own chips showed "7.5".
        ?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) }

    if (titleLine == null && yearLine == null && roleLine == null && ratingLine == null) {
        return
    }

    Column(modifier = modifier) {
        titleLine?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = KBTextHi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Gated on the surface's settle signal (spec 2026-11-30): a
                // tile painted during a saturated rail load keeps its ellipsis.
                modifier = Modifier.kbFocusMarquee(focused, LocalMarqueeSettled.current)
            )
        }

        if (yearLine != null || roleLine != null || ratingLine != null) {
            val parts = listOfNotNull(yearLine, roleLine, ratingLine)
            Text(
                text = parts.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = KBTextLo,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = if (titleLine != null) 2.dp else 0.dp)
                    // Only a role line can be long enough to need it; every
                    // caption without a role keeps its still, ellipsised line.
                    .then(
                        if (roleLine != null) {
                            Modifier.kbFocusMarquee(focused, LocalMarqueeSettled.current)
                        } else {
                            Modifier
                        }
                    )
            )
        }
    }
}
