package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kennyb1201.kbstream.ui.components.DIALOG_PANEL_TEST_TAG
import com.kennyb1201.kbstream.ui.components.kbHeading
import com.kennyb1201.kbstream.ui.components.kbPaneTitle
import com.kennyb1201.kbstream.ui.components.rememberEntranceProgress
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBIconSize
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapeDialog
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBShapeSheet
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate

/**
 * The touch twin of `ui/components/KBDialogPanel.kt`: the app's one dialog
 * plate, laid out for a phone.
 *
 * Same API, same plate (raised fill, 38% accent ring, 22dp inset, the ALL-CAPS
 * accent heading), with the one thing that cannot survive the port: a fixed
 * 560dp width. On a 411dp phone that panel would run off both edges, so the
 * width becomes a *cap* - `fillMaxWidth()` inside `widthIn(max = width)` - and
 * the same 560dp value keeps a tablet dialog from stretching edge to edge.
 *
 * The TV version is also a focus group, because a D-pad can otherwise walk out
 * of an open dialog into the dimmed screen behind it. Touch has no focus to
 * trap: a modal on a phone is a separate layer whose scrim consumes taps, and
 * that scrim belongs to the screen raising the dialog (see the touch context
 * menu, which is the one that needs it). So nothing here consumes input; this
 * composes the plate only, exactly as the TV twin does.
 *
 * It does, however, take the same entrance: a phone dialog used to appear as a
 * hard cut while every M3 sheet around it slid in, which made the app's own
 * dialogs feel like the unpolished ones.
 *
 * Height is bounded the way the TV twin is: `min(500dp, 92% of screen height)`
 * as a `heightIn` cap, so a short dialog stays wrap-content while a tall one
 * fits the viewport (phone landscape included). A dialog with a scrollable
 * region must give it `Modifier.weight(1f, fill = false)` so the list absorbs
 * the cap and the header and footer stay pinned and visible.
 */
/**
 * Full-screen dialog host for tall touch dialogs: the panel gets the whole
 * safe area minus the 12dp edge gutter, and the IME shrinks it instead of
 * covering the footer.
 */
@Composable
fun TouchDialogHost(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
fun KBDialogPanel(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    width: Dp = 560.dp,
    fillHeight: Boolean = false,
    maxHeight: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val enter = rememberEntranceProgress()
    val configuration = LocalConfiguration.current
    val screenHeightDp = configuration.screenHeightDp
    val screenWidthDp = configuration.screenWidthDp
    val panelMaxHeight = maxHeight ?: if (screenHeightDp <= 0) {
        500.dp
    } else {
        minOf(500.dp, (screenHeightDp * 0.92f).dp)
    }
    val panelWidth = if (screenWidthDp > 0) {
        minOf(width, (screenWidthDp - 24).coerceAtLeast(0).dp)
    } else {
        width
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = panelWidth)
            .testTag(DIALOG_PANEL_TEST_TAG)
            .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier.heightIn(max = panelMaxHeight))
            .graphicsLayer {
                alpha = enter.value
                val scale = 0.96f + 0.04f * enter.value
                scaleX = scale
                scaleY = scale
            }
            .kbPaneTitle(title)
            .kbDialogPlate(),
        shape = KBShapeDialog,
        color = Color.Transparent,
        contentColor = KBTextHi,
        border = null
    ) {
        Column(
            modifier = Modifier
                .padding(22.dp)
                .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KBPanelHeading(title = title, subtitle = subtitle)
            content()
        }
    }
}

/**
 * A bottom-sheet plate for the menus a phone raises from a long press.
 *
 * This is the sheet *chrome* only - the drag handle, the panel corner and the
 * safe-area padding - so a screen can host it in a Material 3
 * `ModalBottomSheet` (which owns the scrim, the swipe-to-dismiss and Back)
 * without re-deriving the brand's plate each time. [content] gets a
 * [ColumnScope] and is expected to start with a heading; see
 * [com.kennyb1201.kbstream.ui.components.touch.KBPanelHeading].
 */
/** The one floating bottom-sheet shape: the theme's 28dp sheet token, inset 12dp. */
val KBSheetShape = KBShapeSheet

/**
 * The one floating sheet host for phone long-press menus.
 *
 * The 12dp gutter belongs to the sheet CONTENT, never to the
 * `ModalBottomSheet` container modifier: padding that container moves the
 * inset inside Material's own anchor and drag geometry instead of moving the
 * plate, which is how the rows lost their first try at a tap. The M3 container
 * is square and transparent; the inner [Surface] owns the plate, corners and
 * scrim layering. Menus open fully expanded - there is no useful half state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KBModalSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RectangleShape,
        containerColor = Color.Transparent,
        contentColor = KBTextHi,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = null
    ) {
        Box(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            Surface(
                shape = KBSheetShape,
                color = KBSurfaceRaised.copy(alpha = 0.94f),
                contentColor = KBTextHi
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        KBSheetDragHandle()
                    }
                    content()
                }
            }
        }
    }
}

/** The one sheet drag handle: a 48x4dp low pill. */
@Composable
fun KBSheetDragHandle() {
    Box(
        modifier = Modifier
            .padding(vertical = 10.dp)
            .width(48.dp)
            .height(4.dp)
            .background(KBTextLo.copy(alpha = 0.35f), KBShapePill)
    )
}

/** One shared phone sheet row: icon disc, label, reason and trailing state. */
@Composable
fun KBSheetRow(
    label: String,
    description: String? = null,
    isDestructive: Boolean = false,
    isEnabled: Boolean = true,
    icon: ImageVector? = null,
    trailingText: String? = null,
    selected: Boolean = false,
    showChevron: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(KBShapeRow)
            .clickable(enabled = isEnabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (icon != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        when {
                            !isEnabled -> KBTextLo.copy(alpha = 0.12f)
                            isDestructive -> KBDanger.copy(alpha = 0.18f)
                            else -> KBAccent.copy(alpha = 0.18f)
                        },
                        CircleShape
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = when {
                        !isEnabled -> KBTextLo
                        isDestructive -> KBDanger
                        else -> KBAccentText
                    },
                    modifier = Modifier.size(KBIconSize.lg)
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = if (icon != null) 12.dp else 0.dp)
        ) {
            Text(
                text = label,
                color = when {
                    !isEnabled -> KBTextLo
                    isDestructive -> KBDanger
                    else -> KBTextHi
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            description?.takeIf { it.isNotBlank() }?.let { line ->
                Text(
                    text = line,
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = KBAccentText,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .size(KBIconSize.lg)
            )
        } else if (trailingText != null) {
            Text(
                text = trailingText,
                color = if (isDestructive) KBDanger else KBTextLo,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = KBTextLo,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(KBIconSize.lg)
            )
        }
    }
}

@Composable
fun KBSheetContent(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        content()
    }
}

/**
 * One row of the shared "Add to list…" picker, for a finger.
 *
 * The picker itself is one dialog with one data path (the local lists, the
 * MDBList watchlist and lists, the Trakt shelves, and the create row). Only its
 * rows change hands: the TV row is a focus surface that takes Select from a
 * remote and nothing at all from a thumb, which made "Add to list…" a dead end
 * on a phone even though the menu that opens it is a sheet. This is the touch
 * twin - same label, sublabel and trailing verdict, as a tappable plate.
 */
@Composable
fun TouchPickerRow(
    label: String,
    sublabel: String,
    trailing: String?,
    trailingAccent: Boolean,
    trailingError: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KBCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = KBTextHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = KBTextLo,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            trailing?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        trailingError -> KBDanger
                        trailingAccent -> KBAccentText
                        else -> KBTextLo
                    },
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }
    }
}

/** The heading row a [KBSheetContent] or a [KBDialogPanel] body can share. */
@Composable
fun KBPanelHeading(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.kbPaneTitle(title)) {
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
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
