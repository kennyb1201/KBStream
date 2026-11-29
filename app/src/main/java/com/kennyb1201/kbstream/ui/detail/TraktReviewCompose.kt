package com.kennyb1201.kbstream.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.data.trakt.TraktCommentOutcome
import com.kennyb1201.kbstream.data.trakt.traktReviewLongEnough
import com.kennyb1201.kbstream.data.trakt.traktReviewWordCount
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.settings.AnimeDialogField
import com.kennyb1201.kbstream.ui.settings.AnimeDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The review composer, on either surface (spec 2026-11-29, E2/F4).
 *
 * ONE dialog, two plates, the shape the Settings anime dialogs already use
 * (`AnimeDialogPanel`): the TV side is the D-pad plate with a `BasicTextField`
 * that brings up the leanback keyboard, the phone side the touch plate with a
 * soft keyboard. Nothing new was built for input - only the two flags the
 * composer needs (multi-line, and a caret to open onto) were added to that
 * field.
 *
 * The dialog owns the TEXT, not the post. Its parent owns [pending] and
 * [error], so a failed post leaves the dialog composed - the viewer's review is
 * still there, editable, with one line saying what happened. That is the whole
 * reason the composer is a dialog and not a hoisted form state: nothing is
 * toasted, nothing is swallowed, and a retry costs one press instead of a
 * retype.
 *
 * A successful post closes it (the parent stops composing the dialog) and the
 * review appears at the head of the rail, so there is no success message to
 * show: the result IS the feedback.
 */
@Composable
internal fun TraktReviewCompose(
    phone: Boolean,
    pending: Boolean,
    error: TraktCommentOutcome?,
    onDismiss: () -> Unit,
    onPost: (text: String, spoiler: Boolean) -> Unit,
    onReconnect: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var spoiler by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }

    // A dialog that opens onto a review should be ready to type into: focus the
    // field on the first frames. Retried frame by frame because a Dialog's
    // first focusable node is not attached yet on the frame it is composed -
    // the same loop the anime username dialog uses for its primary action.
    if (!phone) {
        LaunchedEffect(Unit) {
            var landed = false
            var attempts = 0
            while (!landed && attempts < 12) {
                withFrameNanos { }
                landed = runCatching { fieldFocus.requestFocus() }.getOrDefault(false)
                attempts++
            }
        }
    }

    val enough = traktReviewLongEnough(text)
    val errorLine = traktReviewErrorCopy(error)

    Dialog(onDismissRequest = onDismiss) {
        AnimeDialogPanel(phone = phone, title = "Write a review") {
            Text(
                text = "Your review is posted to Trakt with the review flag, so it " +
                    "shows beside the other reviews on this title.",
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            AnimeDialogField(
                phone = phone,
                value = text,
                onValueChange = { entered -> text = entered },
                placeholder = "What did you think?",
                modifier = Modifier.fillMaxWidth(),
                multiline = true,
                focusRequester = if (phone) null else fieldFocus
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${traktReviewWordCount(text)} words",
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
                if (!enough) {
                    Text(
                        text = "Reviews need at least 5 words",
                        color = KBAccent,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp
                    )
                }
            }

            if (errorLine != null) {
                Text(
                    text = errorLine,
                    color = KBAccent,
                    style = MaterialTheme.typography.bodySmall
                )
                if (error is TraktCommentOutcome.Auth) {
                    ComposeButton(
                        phone = phone,
                        label = "RECONNECT",
                        enabled = true,
                        onClick = onReconnect
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ComposeButton(
                    phone = phone,
                    label = if (spoiler) "SPOILER: ON" else "SPOILER: OFF",
                    enabled = !pending,
                    onClick = { spoiler = !spoiler }
                )
                ComposeButton(
                    phone = phone,
                    label = if (pending) "POSTING…" else "POST",
                    enabled = enough && !pending,
                    onClick = { onPost(text.trim(), spoiler) }
                )
                ComposeButton(
                    phone = phone,
                    label = "CANCEL",
                    enabled = true,
                    onClick = onDismiss
                )
            }
        }
    }
}

/**
 * What a non-landed post says, in one line, in the composer (F4).
 *
 * AUTH is the one case with an action beside it (the dialog adds the reconnect
 * button); REJECTED prefers Trakt's own wording, because only the server knows
 * why it refused this text. Everything else is one sentence the viewer can act
 * on by pressing Post again.
 */
internal fun traktReviewErrorCopy(outcome: TraktCommentOutcome?): String? = when (outcome) {
    null, is TraktCommentOutcome.Landed -> null
    TraktCommentOutcome.Paused -> "Trakt is busy right now — try again in a moment."
    TraktCommentOutcome.Auth -> "Trakt sign-in expired — reconnect in Settings."
    is TraktCommentOutcome.Rejected ->
        outcome.message?.takeIf { it.isNotBlank() }
            ?: "Trakt refused this review — edit it and try again."
    TraktCommentOutcome.NoIds,
    TraktCommentOutcome.NoAnswer -> "Couldn't post — check the connection and try again."
}

/** One button of the composer, on the plate that raised it. */
@Composable
private fun ComposeButton(
    phone: Boolean,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    if (phone) {
        TouchKBButton(label = label, enabled = enabled, onClick = onClick)
    } else {
        TvKBButton(label = label, enabled = enabled, onClick = onClick)
    }
}

/**
 * The entry point that opens the composer, or the connect page (F5).
 *
 * Present whether or not the rail has rows - a title nobody has reviewed is
 * exactly when its first review is written - and honest about being
 * disconnected: a composer that cannot post is worse than a connect page.
 */
@Composable
internal fun TraktReviewTile(
    phone: Boolean,
    connected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (phone) {
        TouchKBButton(
            label = if (connected) "Write a review" else "Connect Trakt to review",
            modifier = modifier,
            onClick = onClick
        )
    } else {
        TvKBButton(
            label = if (connected) "WRITE A REVIEW" else "CONNECT TRAKT TO REVIEW",
            modifier = modifier,
            onClick = onClick
        )
    }
}
