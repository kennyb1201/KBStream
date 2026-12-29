package com.kennyb1201.kbstream.ui.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.debrid.TorBoxReviewRow
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The "Review N unowned cloud titles" confirmation, shared by the TV pane and
 * the phone pane so both resolve the same rows, pre-select the same ones and
 * spell the same words.
 *
 * What it is for: a cloud title in this profile's list that no profile has
 * watched and no sibling profile lists cannot be told apart from one of the
 * viewer's own unwatched cloud titles by any stored fact (see
 * [com.kennyb1201.kbstream.data.debrid.torboxUnattributableRows]). The round
 * refuses to guess and files the rows here instead.
 *
 * Pre-selected: rows the sync itself stamped, because the sync definitely wrote
 * them. Unticked: unmarked rows, which may be hand-adds. Confirming removes the
 * ticked rows through the same tombstoning path as the cleanup, so a later
 * round cannot put them back; KEEP leaves every row, queued, exactly as it was.
 *
 * The action row is PINNED to the bottom of the dialog, and it is the list's
 * SIBLING rather than a plate drawn over the list (2026-12-13, TorBox focus
 * spec F2b). It was an overlay on the list's last strip; that put the final
 * title row's bounds underneath the KEEP/REMOVE plate, and focus search upward
 * from KEEP then found no candidate - focus landed on KEEP and never moved off
 * it, which is the 22:09 EST field report. The queue is long by nature, so the
 * list stays height-capped against the room the dialog actually has and the row
 * still cannot be pushed out of the panel (a confirm button that scrolls with
 * the rows ends up below the fold - the field hit exactly that on another
 * untick screen). The row keeps its live selected count beside the buttons.
 *
 * [filedCount] is how many titles the round filed, which is not necessarily how
 * many still resolve: a row removed elsewhere since the round has no title, year
 * or type to show. The dialog states both numbers, so the queue can never look
 * shorter than the record without saying where the rest went.
 */
@Composable
internal fun TorBoxReviewDialog(
    rows: List<TorBoxReviewRow>,
    filedCount: Int,
    onKeep: () -> Unit,
    onRemove: (List<TorBoxReviewRow>) -> Unit
) {
    TorBoxKidsDoorGate {
        TorBoxReviewDialogContent(rows, filedCount, onKeep, onRemove)
    }
}

@Composable
private fun TorBoxReviewDialogContent(
    rows: List<TorBoxReviewRow>,
    filedCount: Int,
    onKeep: () -> Unit,
    onRemove: (List<TorBoxReviewRow>) -> Unit
) {
    var selected by remember(rows) {
        mutableStateOf(rows.filter { it.preSelected }.map { it.key }.toSet())
    }
    // KEEP is the safe answer, so it takes focus: a D-pad press that lands in
    // the dialog must not be able to remove a row by itself.
    val keepFocusRequester = remember { FocusRequester() }

    androidx.compose.ui.window.Dialog(onDismissRequest = onKeep) {
        // The landing effect runs INSIDE the dialog's own composition
        // (2026-12-13, TorBox focus spec F1a/F2a).
        //
        // It used to sit outside this block, in the Settings composition, while
        // its target - KEEP - is composed in the dialog window's own
        // subcomposition, and it gave up after twelve frames (~200ms) whether
        // the request landed or not. Window focus is handed over by the window
        // manager, not by composition, so on a slow TV that budget can run out
        // with the dialog window not yet focused: every attempt returns false,
        // nothing in the dialog is lit, and the D-pad keeps driving the screen
        // behind the scrim. That is the field report - "it doesnt let me focus
        // at all".
        //
        // The effect therefore runs where its target lives, and it retries
        // until the request SUCCEEDS instead of counting frames: it is
        // cancelled when the dialog leaves composition (onKeep / onRemove), so
        // the dialog's own lifetime is the real bound. The attempt count is
        // logged so a future regression is visible in a logcat instead of
        // silent.
        LaunchedEffect(keepFocusRequester) {
            var attempts = 0
            while (attempts < FOCUS_LANDING_MAX_ATTEMPTS) {
                withFrameNanos { }
                attempts++
                if (runCatching { keepFocusRequester.requestFocus() }.getOrDefault(false)) {
                    Log.i(FOCUS_TAG, "KEEP took focus after $attempts frame(s)")
                    return@LaunchedEffect
                }
            }
            Log.w(FOCUS_TAG, "KEEP never took focus in $attempts frames")
        }
        SettingsModalHold()
        KBDialogPanel(title = stringResource(R.string.settings_unowned_cloud_titles)) {
            Text(
                text = UNOWNED_REVIEW_BODY,
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = filedCountLine(shown = rows.size, filed = filedCount),
                color = KBTextHi,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = UNOWNED_REVIEW_REMOVAL,
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall
            )

            // The list above, the action row below, both in this column: the
            // rows are never underneath the buttons, so Up from KEEP is an
            // ordinary focus search into the list.
            Column(modifier = Modifier.fillMaxWidth()) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    // The row's height is still reserved, so the list cannot
                    // grow the panel past the room the dialog has.
                    val listCap = (maxHeight - ROW_HEIGHT).coerceIn(96.dp, 340.dp)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = listCap),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(rows, key = { it.key }) { row ->
                            val ticked = row.key in selected
                            KBCard(
                                onClick = {
                                    selected = if (ticked) {
                                        selected - row.key
                                    } else {
                                        selected + row.key
                                    }
                                },
                                shape = KBShapeRow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(KBSurfaceRaised, KBShapeRow)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .border(
                                                1.dp,
                                                if (ticked) KBAccent else KBTextLo,
                                                KBShapeSmall
                                            )
                                            .background(
                                                if (ticked) KBAccent else Color.Transparent,
                                                KBShapeSmall
                                            )
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.item.title,
                                            color = KBTextHi,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                row.item.year?.let { append("$it · ") }
                                                append(
                                                    if (row.item.mediaType.isSeries()) {
                                                        "Series"
                                                    } else {
                                                        "Movie"
                                                    }
                                                )
                                                if (row.item.origin.isSyncMark()) {
                                                    append(" · added by sync")
                                                }
                                            },
                                            color = KBTextLo,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // The action row: a sibling of the list, pinned to the bottom
                // of the dialog, on an opaque plate so it reads as a bar.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KBSurface, KBShapeRow)
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = if (selected.size == 1) {
                            "1 selected"
                        } else {
                            "${selected.size} selected"
                        },
                        color = KBTextLo,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    KBButton(
                        label = stringResource(R.string.settings_keep),
                        modifier = Modifier.focusRequester(keepFocusRequester),
                        onClick = onKeep
                    )
                    KBButton(
                        label = if (selected.size == 1) {
                            "REMOVE 1"
                        } else {
                            "REMOVE ${selected.size}"
                        },
                        // KBDanger is a plate tint; on the raised plate
                        // under the accent focus glow its label washed out
                        // (the field's photo). The lit tone keeps the
                        // destructive reading and the text readable.
                        labelColor = KBDangerHi,
                        enabled = selected.isNotEmpty(),
                        onClick = { onRemove(rows.filter { it.key in selected }) }
                    )
                }
            }
        }
    }
}

/** The action row's height, reserved against the list's cap. */
private val ROW_HEIGHT = 56.dp

/** Logcat tag for the dialog's focus landing. */
private const val FOCUS_TAG = "TORBOX_REVIEW"

/**
 * How many frames the landing loop tries before it gives up and says so.
 *
 * This is a safety stop, not the old budget: the loop returns the moment the
 * request succeeds, and it is cancelled when the dialog leaves composition. Ten
 * seconds is far past any window-focus handover a TV has shown, and a run that
 * reaches it logs a warning instead of failing silently.
 */
private const val FOCUS_LANDING_MAX_ATTEMPTS = 600

/**
 * The queue's explanation, and what removal also touches - the same words in
 * both panes' dialogs. Stated once here because the phone's twin differs only in
 * its controls (see [com.kennyb1201.kbstream.ui.mobile.TorBoxReviewDialogMobile]).
 */
internal const val UNOWNED_REVIEW_BODY =
    "These titles are in your TorBox cloud and in this profile's list, but nothing " +
        "says whose they are: no profile has watched them and no other profile lists " +
        "them. The selected ones were added by the sync. Untick anything that is " +
        "yours, then remove the rest."

internal const val UNOWNED_REVIEW_REMOVAL =
    "Removing also drops the MDBList and Trakt copies where those APIs allow it. " +
        "Simkl has no removal call: a Simkl copy is hidden here and can be removed " +
        "on simkl.com."

/**
 * The queue's own count, stated against the record it came from: the viewer can
 * see that every filed title is either listed or accounted for.
 *
 * Internal rather than private because the phone's twin
 * ([com.kennyb1201.kbstream.ui.mobile.TorBoxReviewDialogMobile]) states the same
 * line in the same words - the two dialogs differ in their controls, never in
 * what they tell the viewer.
 */
internal fun filedCountLine(shown: Int, filed: Int): String = when {
    filed <= 0 -> "Nothing filed for review."
    shown <= 0 -> "None of the $filed filed titles is still in this list."
    shown < filed ->
        "Showing $shown of $filed filed titles — the other ${filed - shown} " +
            "left this list since the round."
    else -> "All $filed filed titles are listed."
}

internal fun String.isSeries(): Boolean = lowercase() == "tv" || lowercase() == "series"

internal fun com.kennyb1201.kbstream.data.library.LibraryOrigin.isSyncMark(): Boolean =
    this == com.kennyb1201.kbstream.data.library.LibraryOrigin.TORBOX_SYNC
