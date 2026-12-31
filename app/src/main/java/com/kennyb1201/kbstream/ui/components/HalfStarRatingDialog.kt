package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.library.EpisodeRatingStore
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBOnAccent

/**
 * H4/H5: the shared half-star rating door (0.5 steps on the 1-10 scale) for
 * episodes, seasons and the in-player rating panel. It never writes the title
 * rating; callers choose the local store scope and whether the profile is a
 * kids profile (local-only note).
 */
@Composable
fun HalfStarRatingDialog(
    title: String,
    current: Double?,
    onPick: (Double) -> Unit,
    onCancel: () -> Unit,
    subtitle: String? = null,
    phone: Boolean = false,
    kidsLocalOnly: Boolean = false,
    onRemove: (() -> Unit)? = null
) {
    Dialog(onDismissRequest = onCancel) {
        if (phone) {
            TouchDialogPanel(
                title = title,
                subtitle = subtitle?.takeIf { it.isNotBlank() }
            ) {
                HalfStarPicker(
                    current = current,
                    phone = phone,
                    kidsLocalOnly = kidsLocalOnly,
                    onPick = onPick,
                    onCancel = onCancel,
                    onRemove = onRemove
                )
            }
        } else {
            KBDialogPanel(
                title = title,
                subtitle = subtitle?.takeIf { it.isNotBlank() }
            ) {
                HalfStarPicker(
                    current = current,
                    phone = phone,
                    kidsLocalOnly = kidsLocalOnly,
                    onPick = onPick,
                    onCancel = onCancel,
                    onRemove = onRemove
                )
            }
        }
    }
}

@Composable
private fun HalfStarPicker(
    current: Double?,
    phone: Boolean,
    kidsLocalOnly: Boolean,
    onPick: (Double) -> Unit,
    onCancel: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val values = remember {
        (1..20).map { step -> step * EpisodeRatingStore.STEP }
    }
    val columns = if (phone) 5 else 10
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { initialFocus.requestFocus() } }

    Column(modifier = Modifier.fillMaxWidth()) {
        values.chunked(columns).forEach { rowValues ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowValues.forEach { value ->
                    val selected = current != null &&
                        kotlin.math.abs(current - value) < 0.01
                    val label = EpisodeRatingStore.formatRating(value)
                    val desc = stringResource(R.string.episode_rate_half_star_desc, label)
                    KBCard(
                        onClick = { onPick(value) },
                        shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .then(
                                if (value == EpisodeRatingStore.normalizeRating(current ?: 5.0)) {
                                    Modifier.focusRequester(initialFocus)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) KBAccent else Color.Transparent,
                                    com.kennyb1201.kbstream.ui.theme.KBShapePill
                                )
                                .semantics { contentDescription = desc }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) KBOnAccent else com.kennyb1201.kbstream.ui.theme.KBTextHi,
                                style = TvMaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
        if (kidsLocalOnly) {
            Text(
                text = stringResource(R.string.rating_dialog_kids_local_only),
                color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        val caption = current?.let { EpisodeRatingStore.formatRating(it) }
            ?: stringResource(R.string.rating_caption_none)
        Text(
            text = caption,
            color = com.kennyb1201.kbstream.ui.theme.KBTextLo,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
        )
        if (current != null && onRemove != null) {
            RatingDialogRowPublic(
                label = stringResource(R.string.rating_remove),
                isDestructive = true,
                onClick = onRemove
            )
        }
        RatingDialogRowPublic(
            label = stringResource(R.string.rating_cancel),
            hint = stringResource(R.string.rating_cancel_hint),
            onClick = onCancel
        )
    }
}

/** Small full-width action row matching the title rating dialog's rows. */
@Composable
private fun RatingDialogRowPublic(
    label: String,
    hint: String = label,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    Box(modifier = Modifier.padding(top = 6.dp)) {
        KBCard(
            onClick = onClick,
            shape = com.kennyb1201.kbstream.ui.theme.KBShapePill,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = label,
                color = if (isDestructive) {
                    com.kennyb1201.kbstream.ui.theme.KBDanger
                } else {
                    com.kennyb1201.kbstream.ui.theme.KBTextHi
                },
                style = TvMaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = hint }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }
    }
}
