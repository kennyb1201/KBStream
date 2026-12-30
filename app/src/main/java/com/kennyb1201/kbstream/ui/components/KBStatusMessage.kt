package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBShapePanel
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.android.awaitFrame

/**
 * The app's ONE status card: the loading spinner, the "nothing here" line and
 * the error line all render as this same centered pill on a [KBSurface] plate.
 *
 * Every browse screen needs those three states, and before this they each did
 * it their own way — the actor page had this card, while the genre / decade /
 * studio pages dropped a bare `Text("Nothing found for …")` straight into a
 * LazyColumn (no style, no color, no padding, flush against the left edge,
 * misaligned with the 20dp-inset rails around it) and a raw spinner in the
 * top-left corner. One shared component is what makes a failed load, an empty
 * result and a spinner recognizable as the same kind of thing wherever the
 * user meets them.
 *
 * [loading] swaps the icon for a spinner; otherwise [icon] is drawn as-is
 * (emoji carry their own color, unlike a tinted vector).
 *
 * [onRetry] adds a focusable action card under the pill. Pass it from a state
 * where the screen has nothing else to offer: a failed load, or a Home whose
 * every rail the viewer has hidden. The card takes focus itself, because with
 * nothing focused the OK button on a remote goes nowhere — see the comment in
 * the body.
 *
 * Callers that place this inside a `LazyColumn` item should pass
 * `Modifier.fillParentMaxSize()` so the card centers in the rail viewport
 * rather than sitting at the top of the item's content height.
 */
@Composable
fun KBStatusMessage(
    message: String,
    // An optional heading over the pill, for the states that have two things to
    // say: WHAT happened ("No guide data") and the one line of detail under it
    // ("program information is not available for this channel"). It lives here
    // rather than in a second component because the guide's own title-plus-plate
    // panel was exactly that second component - it said the same thing as this
    // card in a different voice, which is what made "nothing here" read
    // differently on the guide than on every browse screen. Null (the common
    // case) renders the pill alone, as before.
    title: String? = null,
    loading: Boolean = false,
    icon: String = KB_STATUS_ICON_ERROR,
    onRetry: (() -> Unit)? = null,
    // The action's label, in the app's button casing (ALL CAPS - the same
    // convention the guide's SHOW/HIDE and the feedback toast's UNDO use).
    // Overridable because the action is not always a retry - Home's "all rails
    // hidden" card offers MANAGE RAILS - and a second copy of the
    // focus-grabbing card below would be the thing that drifts. The callback
    // keeps its onRetry name so retry-only call sites need no change.
    actionLabel: String? = null,
    // Batch B5: optional external requester so a caller can hand focus BACK to
    // the retry control after a busy state finishes (null keeps the internal one).
    retryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val retryRequester = remember { FocusRequester() }
    val isError = !loading && icon == KB_STATUS_ICON_ERROR
    val plateShape = if (message.length > 32) KBShapePanel else KBShapePill

    /*
     * The card fades up where it will sit, once, on first composition.
     *
     * Every loading/empty/error boundary in the app is this one component, and
     * every one of them used to be a hard cut: the skeleton unmounted and the
     * plate was just there (or the plate vanished and a grid was just there).
     * A short fade is the cheapest way to say "this replaced something" without
     * pretending the wait was shorter.
     *
     * Read in graphicsLayer, not in composition: the progress ticks every frame
     * and a composition-phase read would recompose the whole plate (icon, text,
     * retry card and its focus effect) for the length of the fade.
     */
    val enterProgress = rememberEntranceProgress()

    /*
     * Grab focus for the retry card, retrying across frames: the request can
     * land before the card has attached (this whole branch enters the tree in
     * the frame the load fails), and the request is then silently missed.
     *
     * requestFocus() returns false rather than throwing for a node that is not
     * attached yet, so the RETURN VALUE is the success test. runCatching's
     * isSuccess only ever means "no exception was thrown" -- which is always
     * true -- so testing that instead exits the loop after a single frame with
     * focus still stranded and the retry unreachable by D-pad. (GuideScreen's
     * action row documents the same trap.)
     *
     * Keyed on whether there IS a retry, not on the lambda: a lambda key is a
     * new identity on every recomposition, which would re-run this effect
     * continuously and keep yanking focus back to this card.
     */
    LaunchedEffect(onRetry != null, isError) {
        // Error plates never pull focus to Retry: if the viewer was reading
        // something, focus stays where it is when the failure appears.
        if (onRetry == null || isError) return@LaunchedEffect
        var focused = false
        var attempts = 0
        while (!focused && attempts < 12) {
            awaitFrame()
            focused = runCatching { retryRequester.requestFocus() }
                .getOrDefault(false)
            attempts++
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .graphicsLayer {
                alpha = enterProgress.value
                // A hair of scale, so the plate reads as arriving rather than
                // as a crossfade of two static screens.
                val scale = 0.97f + 0.03f * enterProgress.value
                scaleX = scale
                scaleY = scale
            }
        ) {
            title?.takeIf { it.isNotBlank() }?.let { heading ->
                Text(
                    text = heading,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .shadow(12.dp, plateShape, clip = false)
                    .background(KBSurfaceRaised.copy(alpha = 0.82f), plateShape)
                    .border(
                        1.dp,
                        if (isError) KBDanger.copy(alpha = 0.55f) else KBTextLo.copy(alpha = 0.18f),
                        plateShape
                    )
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(
                            if (isError) KBDanger.copy(alpha = 0.18f) else KBAccent.copy(alpha = 0.18f)
                        )
                ) {
                    if (loading) {
                        KBSpinner(size = 18.dp, strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = statusIcon(icon),
                            contentDescription = null,
                            tint = if (isError) KBDanger else KBAccentText,
                            modifier = Modifier.size(KBIconSize.md)
                        )
                    }
                }
                Text(
                    message,
                    color = if (isError) KBTextHi else KBTextLo,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            if (onRetry != null) {
                KBCard(
                    onClick = onRetry,
                    shape = KBShapePill,
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .focusRequester(retryFocusRequester ?: retryRequester)
                ) {
                    Text(actionLabel ?: stringResource(R.string.action_retry))
                }
            }
        }
    }
}

/** Semantic status icon keys; drawn as vectors in an accent-wash disc. */
const val KB_STATUS_ICON_ERROR = "error"
const val KB_STATUS_ICON_EMPTY = "empty"
const val KB_STATUS_ICON_WAITING = "waiting"
const val KB_STATUS_ICON_CALENDAR = "calendar"
const val KB_STATUS_ICON_INBOX = "inbox"

private fun statusIcon(key: String): ImageVector = when (key) {
    KB_STATUS_ICON_EMPTY -> Icons.Filled.Search
    KB_STATUS_ICON_CALENDAR -> Icons.Filled.DateRange
    KB_STATUS_ICON_WAITING, KB_STATUS_ICON_INBOX -> Icons.Filled.Info
    else -> Icons.Filled.Warning
}

/** Shared copy so every screen's spinner reads the same. */
const val KB_STATUS_LOADING = "Loading…"
