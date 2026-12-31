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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.trakt.TraktCommentOutcome
import com.kennyb1201.kbstream.data.trakt.traktReviewLongEnough
import com.kennyb1201.kbstream.data.trakt.traktReviewWordCount
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.settings.AnimeDialogField
import com.kennyb1201.kbstream.ui.settings.AnimeDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBAccentText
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
    onReconnect: () -> Unit,
    draftKey: String = "",
    initialText: String = "",
    initialSpoiler: Boolean = false,
    onDraftChange: (text: String, spoiler: Boolean) -> Unit = { _, _ -> }
) {
    var text by remember(draftKey) { mutableStateOf(initialText) }
    var spoiler by remember(draftKey) { mutableStateOf(initialSpoiler) }

    fun saveDraft() {
        onDraftChange(text, spoiler)
    }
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
        AnimeDialogPanel(phone = phone, title = stringResource(R.string.trakt_review_title)) {
            Text(
                text = stringResource(R.string.trakt_review_posted_note),
                color = KBTextLo,
                style = MaterialTheme.typography.bodyMedium
            )

            AnimeDialogField(
                phone = phone,
                value = text,
                onValueChange = { entered ->
                    text = entered
                    saveDraft()
                },
                placeholder = stringResource(R.string.trakt_review_placeholder),
                modifier = Modifier.fillMaxWidth(),
                multiline = true,
                focusRequester = if (phone) null else fieldFocus
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.trakt_review_words,
                        traktReviewWordCount(text)
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp
                )
                if (!enough) {
                    Text(
                        text = stringResource(R.string.trakt_review_min_words),
                        color = KBAccentText,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp
                    )
                }
            }

            if (errorLine != null) {
                Text(
                    text = errorLine,
                    color = KBAccentText,
                    style = MaterialTheme.typography.bodySmall
                )
                if (error is TraktCommentOutcome.Auth) {
                    ComposeButton(
                        phone = phone,
                        label = stringResource(R.string.trakt_review_reconnect),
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
                    label = if (spoiler) {
                        stringResource(R.string.trakt_review_spoiler_on)
                    } else {
                        stringResource(R.string.trakt_review_spoiler_off)
                    },
                    enabled = !pending,
                    onClick = {
                        spoiler = !spoiler
                        saveDraft()
                    }
                )
                ComposeButton(
                    phone = phone,
                    label = if (pending) {
                        stringResource(R.string.trakt_review_posting)
                    } else {
                        stringResource(R.string.trakt_review_post)
                    },
                    enabled = enough && !pending,
                    onClick = { onPost(text.trim(), spoiler) }
                )
                ComposeButton(
                    phone = phone,
                    label = stringResource(R.string.action_cancel),
                    enabled = true,
                    onClick = onDismiss
                )
            }
        }
    }
}

/**
 * B2/A6: the composer's draft, keyed by profile-scoped title so navigating
 * away keeps the viewer's words without one profile inheriting another's.
 */
internal object ReviewDraftMemory {
    private val drafts = LinkedHashMap<String, Pair<String, Boolean>>()
    private const val MAX_DRAFTS = 16

    @Synchronized
    fun read(key: String): Pair<String, Boolean>? {
        return drafts[profileScopedDetailKey(key)]
    }

    @Synchronized
    fun save(key: String, text: String, spoiler: Boolean) {
        if (key.isBlank()) return
        val scoped = profileScopedDetailKey(key)
        drafts.remove(scoped)
        if (text.isEmpty() && !spoiler) return
        drafts[scoped] = text to spoiler
        while (drafts.size > MAX_DRAFTS) {
            drafts.remove(drafts.keys.first())
        }
    }

    @Synchronized
    fun clear(key: String) {
        drafts.remove(profileScopedDetailKey(key))
    }

    @Synchronized
    fun reset() {
        drafts.clear()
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
@Composable
internal fun traktReviewErrorCopy(outcome: TraktCommentOutcome?): String? = when (outcome) {
    null, is TraktCommentOutcome.Landed -> null
    TraktCommentOutcome.Paused -> stringResource(R.string.trakt_review_error_paused)
    TraktCommentOutcome.Auth -> stringResource(R.string.trakt_review_error_auth)
    is TraktCommentOutcome.Rejected ->
        outcome.message?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.trakt_review_error_rejected)
    TraktCommentOutcome.NoIds,
    TraktCommentOutcome.NoAnswer -> stringResource(R.string.trakt_review_error_generic)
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
            label = if (connected) {
                stringResource(R.string.trakt_review_title)
            } else {
                stringResource(R.string.trakt_review_tile_connect)
            },
            modifier = modifier,
            onClick = onClick
        )
    } else {
        TvKBButton(
            label = if (connected) {
                stringResource(R.string.trakt_review_tile_write_tv)
            } else {
                stringResource(R.string.trakt_review_tile_connect_tv)
            },
            modifier = modifier,
            onClick = onClick
        )
    }
}
