package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.ui.screensaver.ScreensaverShellHold
import com.kennyb1201.kbstream.ui.screensaver.screensaverShellActivity
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate

internal const val DIALOG_PANEL_TEST_TAG = "kb_dialog_panel"

/**
 * The app's one dialog plate.
 *
 * A dialog is chrome the viewer meets on top of a screen they were already
 * using, so its plate, its ring and its heading have to look the same wherever
 * it is raised. They did not: the guide's three dialogs drew the panel
 * themselves - raised fill, a 45%-opacity ring, 20dp of padding, a heading at
 * titleMedium or a bold titleLarge - while the profile picker's PIN prompt and
 * the add-on manager each picked their own combination, and two of them put the
 * *content* where the heading belongs. This is that chrome, once.
 *
 * [title] is the heading, in the app's ALL-CAPS dialog casing at KBAccent.
 * [subtitle] is the one line of content that belongs beside it (a channel name,
 * a profile name); anything else the dialog shows goes in [content], which is
 * laid out on the 10dp beat every one of these panels already used.
 *
 * The plate scales and fades up on first composition. Every dialog in the app
 * draws through here, so this is where the app's ~115 `Dialog(` call sites get
 * an entrance at all - they had none, while the feedback toast had fade+slide.
 * The animation lives inside the panel rather than in an `AnimatedVisibility`
 * around it because a Dialog window does not reliably run that exit: the plate
 * mounts, then animates where it is drawn. [enterFromBottom] adds the small
 * upward rise a bottom-docked sheet needs to read as rising off the edge.
 *
 * The panel is capped at `min(500dp, 92% of screen height)` as a `heightIn`
 * bound, not a fixed height, so short dialogs keep their wrap-content size.
 * A dialog with a scrollable region must give that region
 * `Modifier.weight(1f, fill = false)`: the list absorbs the height bound
 * (and shrinks only when it would overflow) while the header and footer stay
 * pinned and visible inside the panel.
 */
@Composable
fun KBDialogPanel(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    width: Dp = 560.dp,
    enterFromBottom: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    // Every dialog plate is a shell-level window over whatever screen is
    // underneath: hold the shared gate and report its key presses as activity.
    ScreensaverShellHold()
    val enter = rememberEntranceProgress()
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val maxHeight = if (screenHeightDp <= 0) {
        500.dp
    } else {
        minOf(500.dp, (screenHeightDp * 0.92f).dp)
    }
    Column(
        modifier = modifier
            .screensaverShellActivity()
            .width(width)
            .testTag(DIALOG_PANEL_TEST_TAG)
            .heightIn(max = maxHeight)
            .graphicsLayer {
                alpha = enter.value
                val scale = 0.96f + 0.04f * enter.value
                scaleX = scale
                scaleY = scale
                if (enterFromBottom) {
                    translationY = (1f - enter.value) * 24.dp.toPx()
                }
            }
            // Every panel is a focus group, the way PosterContextMenu's is:
            // focus SEARCH stays inside the dialog before it can walk out into
            // the screen behind the scrim. This is the bounded half of that
            // menu's trap on purpose - the other half (consuming Left/Right
            // and the vertical edges) needs the panel to know how many rows it
            // is holding, which only a specific dialog can say, and swallowing
            // Up/Down blindly here would strand focus on the first row.
            .focusGroup()
            .kbPaneTitle(title)
            .kbDialogPlate()
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = KBAccentText,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.kbHeading()
        )
        subtitle?.takeIf { it.isNotBlank() }?.let { text ->
            Text(
                text = text,
                color = KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        content()
    }
}
