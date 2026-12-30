package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.TmdbGenre
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBFocusChip
import com.kennyb1201.kbstream.ui.theme.KBFocusChipInset
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBFocusPressed
import androidx.compose.ui.Alignment
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * A horizontally scrolling genre chip row for the discover screens
 * (services/networks/studios and decades). "All" clears the filter;
 * picking a genre re-runs the screen's rails with the genre ANDed onto the
 * screen's base dimension. Genre and keyword screens don't use it — the
 * genre screen already is a genre browse and keywords are too specific to
 * slice by genre. Mirrors the Library filter-chip visual style and
 * D-pad focus behavior (focus restores to the previously selected chip).
 */
@Composable
fun GenreChipRow(
    genres: List<TmdbGenre>,
    selectedGenreId: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    RailRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        // Room for the focused chip's growth and glow on BOTH edges: a lazy
        // row clips its own content, so the first chip was cut flat along the
        // row's left edge and the last one against the right. See
        // [KBFocusChipInset] - the offset restores the caller's left padding.
        contentPadding = PaddingValues(horizontal = KBFocusChipInset),
        modifier = modifier.offset(x = -KBFocusChipInset)
    ) {
        item {
            DiscoverFilterChip(
                label = stringResource(R.string.app_all),
                selected = selectedGenreId == null,
                focusedInitial = selectedGenreId == null,
                onClick = { onSelect(null) }
            )
        }
        items(genres, key = { it.id }) { genre ->
            DiscoverFilterChip(
                label = genre.name,
                selected = selectedGenreId == genre.id,
                focusedInitial = selectedGenreId == genre.id,
                onClick = { onSelect(genre.id) }
            )
        }
    }
}

/**
 * One genre chip.
 *
 * Built on the TV clickable [Surface] rather than a Box with
 * `.focusable().clickable()`: that stack was TWO focus targets, so a D-pad
 * press landed on the outer one and only the second press reached the
 * clickable — the "press twice to filter" behavior. One Surface means
 * focus, activation and the focused colors are a single target (the same
 * pattern the Library filter chips and the Home rail list use).
 */
@Composable
private fun DiscoverFilterChip(
    label: String,
    selected: Boolean,
    focusedInitial: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(focusedInitial) }
    val shape = KBShapePill
    // A chip recomposes on every focus change, and both borders were rebuilt
    // each time. They are remembered on the one input that shapes them; the
    // defaults call taking them is @Composable and stays inline.
    val restingBorder = remember(selected, shape, KBAccent) {
        Border(
            border = BorderStroke(
                1.dp,
                if (selected) KBAccent.copy(alpha = 0.35f) else KBTextLo.copy(alpha = 0.18f)
            ),
            shape = shape
        )
    }
    val focusedBorder = remember(selected, shape, KBAccent) {
        Border(
            border = BorderStroke(
                2.dp,
                if (selected) KBAccent else KBTextHi
            ),
            shape = shape
        )
    }

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                selected -> KBAccent.copy(alpha = 0.18f)
                focused -> KBSurfaceRaised.copy(alpha = 0.82f)
                else -> KBSurface
            },
            contentColor = when {
                focused -> KBTextHi
                selected -> KBAccentText
                else -> KBTextLo
            },
            // A selected chip draws an accent wash under an accent label, so a
            // focus that ALSO put the label in the accent left the filter this
            // row is currently on - the one the viewer is reading - in one
            // color on one color. Focus deepens the wash a step and takes the
            // label to the light tone, so the chip stays legible AND stays
            // visibly selected; the press needs the same pair, because with
            // nothing set it fell back to exactly the accent-on-accent
            // combination focus used to. The same fix as KBCard's label,
            // BrowseCategoryTab's open tab and the Catalog Builder's chips.
            focusedContainerColor = if (selected) {
                KBAccent.copy(alpha = 0.35f)
            } else {
                KBSurfaceRaised
            },
            focusedContentColor = KBTextHi,
            pressedContainerColor = if (selected) {
                KBAccent.copy(alpha = 0.35f)
            } else {
                KBSurfaceRaised
            },
            pressedContentColor = KBTextHi
        ),
        // The shared focus vocabulary (see KBFocus* in the theme). These are
        // the chips the discover screens are crossed with -- services,
        // networks, studios, decades -- and they were the one chip row in the
        // app that did not move on D-pad focus at all: no growth, and (a tv
        // Surface with no `scale` reports nothing on press either) no
        // press-in. Color and border alone carried the whole cue.
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = KBFocusChip,
            pressedScale = KBFocusPressed
        ),
        // The border belongs to the Surface, not to a `.clip(shape).border()`
        // on the modifier: a caller-side clip wraps the whole Surface, so it
        // pins the animated growth to the chip's layout bounds and swallows
        // the scale -- the pitfall LibraryPicker's row documents. Leaving the
        // clip in place is what made this row look like it had no focus
        // animation even once one was asked for.
        border = ClickableSurfaceDefaults.border(
            border = restingBorder,
            focusedBorder = focusedBorder
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = rememberSettledGlow(
                focused = focused,
                elevation = KBFocusGlowSmall
            )
        ),
        modifier = Modifier
            .semantics { this.selected = selected }
            .onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                // A pill is one line by definition — a squeezed chip is what
                // produced the vertical stack of single letters.
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(6.dp)
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(KBAccent, CircleShape)
                    )
                }
            }
        }
    }
}
