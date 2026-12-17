package com.kennyb1201.kbstream.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.data.tvdb.TvdbConfig
import com.kennyb1201.kbstream.data.tvdb.TvdbOrderOption
import com.kennyb1201.kbstream.ui.components.RailRow
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBFocusGlowSmall
import com.kennyb1201.kbstream.ui.theme.KBShapeCard
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * The per-show `Episode order` control (spec 2026-11-13, F2), for both screens.
 *
 * One row of choices, the aired order first, and nothing at all when the show has
 * no alternate order: S2's "no picker is offered" is a property of this
 * composable rather than a decision each screen makes, so an empty or
 * single-entry list draws nothing.
 *
 * It draws NO data of its own. The numbers on the episode list are where the
 * choice shows; this row only says which numbering they are in, and picking one
 * re-resolves the season in view (see DetailViewModel.selectEpisodeOrder), so the
 * change is visible without a restart.
 *
 * The attribution line is a licensing condition, not decoration: TVDB requires
 * "attribution with a direct link to TheTVDB.com ... to end users viewing
 * metadata from our API" (api-information, read 2026-11-13), and this row is the
 * one place the app shows TVDB-sourced metadata. On TV it is deliberately not
 * focusable (spec 2026-12-16, F3): it is a licensing line, not a control, and
 * opening a browser from the couch is a dead end. On phone it stays tappable.
 */
@Composable
internal fun EpisodeOrderSection(
    options: List<TvdbOrderOption>,
    selected: String?,
    busy: Boolean,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    onChipFocus: ((Int, FocusRequester) -> Unit)? = null,
    chipModifier: (Int) -> Modifier = { Modifier },
    attributionClickable: Boolean = true,
    // TV-only focus language (2dp ring + accent glow). On phone the
    // attribution line is tappable (clickable = true) and D-pad focus cues
    // would only add visual noise to touch selection, so the default ties the
    // cue to the same form-factor signal the attribution uses (spec
    // 2026-12-17, F3.4). TV passes attributionClickable = false.
    focusCues: Boolean = !attributionClickable
) {
    // One choice is not a choice: a show with no alternate order gets no row.
    if (options.size <= 1) return

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = if (busy) "EPISODE ORDER · LOADING" else "EPISODE ORDER",
            color = KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 6.dp)
        )
        RailRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(
                items = options,
                key = { _, option -> option.type.ifEmpty { "official" } }
            ) { index, option ->
                val isSelected = if (option.official) {
                    selected.isNullOrBlank()
                } else {
                    selected == option.type
                }
                val requester = remember(option.type) { FocusRequester() }
                SideEffect { onChipFocus?.invoke(index, requester) }
                OrderChip(
                    label = option.label.uppercase(),
                    selected = isSelected,
                    enabled = !busy,
                    focusCues = focusCues,
                    onClick = { onSelect(option.type.ifEmpty { null }) },
                    modifier = Modifier
                        .focusRequester(requester)
                        .then(chipModifier(index))
                )
            }
        }
        TvdbAttributionLine(clickable = attributionClickable)
    }
}

/**
 * The TVDB attribution line, also drawn when TVDB gap-fill or artwork is on a
 * Detail page without an order picker (spec 2026-12-14, F2/F4).
 *
 * [clickable] is false on TV so the line can never become a silent focus stop;
 * phone keeps the tap that opens TVDB's site.
 */
@Composable
internal fun TvdbAttributionLine(
    modifier: Modifier = Modifier,
    clickable: Boolean = true
) {
    val uriHandler = LocalUriHandler.current
    val base = modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 10.dp)
    Text(
        text = TvdbConfig.ATTRIBUTION,
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = if (clickable) {
            base.clickable {
                runCatching { uriHandler.openUri(TvdbConfig.ATTRIBUTION_URL) }
            }
        } else {
            base
        }
    )
}

@Composable
private fun OrderChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    focusCues: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    // Focus styling is deliberately STATIC (no scale animation), so reduced
    // motion needs no separate branch: ring + fill + glow are sufficient on
    // their own. Four distinct states (spec 2026-12-17, F3.1):
    //   unfocused/unselected - raised surface + faint 1dp border
    //   unfocused/selected   - 0.18 accent fill + accent text + 1dp accent
    //   focused/unselected   - raised fill + KBTextHi + 2dp ring + glow
    //   focused/selected     - solid accent fill + KBVoid text + 2dp ring + glow
    val showFocus = focused && focusCues
    val fillColor = when {
        showFocus && selected -> KBAccent
        showFocus -> KBSurfaceRaised
        selected -> KBAccent.copy(alpha = 0.18f)
        else -> KBSurfaceRaised.copy(alpha = 0.92f)
    }
    val textColor = when {
        showFocus && selected -> KBVoid
        selected -> KBAccent
        else -> KBTextHi
    }
    val borderColor = if (selected || showFocus) KBAccent else KBTextLo.copy(alpha = 0.35f)
    Box(
        modifier = modifier
            // Glow uses the shared small-chip radius, like GenreChip's focus
            // glow; the shadow colour is the accent instead of black. Static
            // elevation keeps reduced-motion users on the same cue.
            .graphicsLayer {
                shadowElevation = if (showFocus) KBFocusGlowSmall.toPx() else 0f
                shape = KBShapeCard
                clip = false
                spotShadowColor = KBAccent
                ambientShadowColor = KBAccent
            }
            .background(fillColor, KBShapeCard)
            // The base border is ALWAYS 1dp, so the chip's size never changes
            // with focus state. Focus draws a 2dp ring as a same-size overlay
            // inside the Box (F3.2), keeping layout stable.
            .border(1.dp, borderColor, KBShapeCard)
            .onFocusChanged { focused = it.isFocused }
            // Always clickable so the chip keeps its focus node while busy; the
            // selection itself is ignored until the in-flight pick settles.
            .clickable(onClick = { if (enabled) onClick() })
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(
                text = label,
                color = textColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (showFocus) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(2.dp, KBAccent, KBShapeCard)
            )
        }
    }
}
