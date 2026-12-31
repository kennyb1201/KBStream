package com.kennyb1201.kbstream.ui.streams

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.maskCredentialText
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/** The row and list context captured at press time for the D2 add offer. */
internal data class TorBoxPendingAddOffer(
    val stream: Stream,
    val allSources: List<Stream>,
    val addons: List<String?>,
    val selectedAddon: String?
)

/** E6: a fuzzy cloud row waiting for confirmation before it plays. */
internal data class TorBoxPendingCloudPlay(
    val stream: Stream,
    val allSources: List<Stream>,
    val addons: List<String?>,
    val selectedAddon: String?
)

/** B3: a manual press whose row declares another episode/show. */
internal data class TorBoxPendingWrongEpisode(
    val stream: Stream,
    val allSources: List<Stream>,
    val addons: List<String?>,
    val selectedAddon: String?,
    val declaredLabel: String,
    val requestedLabel: String
)

/**
 * D2: the press-time offer for a globally cached row the account does not hold.
 * Create-off accepts add-then-play; create-on uses the same dialog to state the
 * account write before it happens. Declining writes nothing. Copy reuses the
 * existing add-cached-torrents strings (Batch D is a zero-string batch).
 */
@Composable
internal fun TorBoxAddOfferDialog(
    errorLine: String? = null,
    confirming: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    TorBoxAddDialogHost(onDismissRequest = { if (!confirming) onDismiss() }) {
        val body: @Composable () -> Unit = {
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play_2),
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    errorLine?.let { line ->
                        Text(
                            text = line,
                            color = KBDangerHi,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .semantics { liveRegion = LiveRegionMode.Assertive }
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = { if (!confirming) onDismiss() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.rating_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = { if (!confirming) onConfirm() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (confirming) {
                                    stringResource(R.string.torbox_web_adding)
                                } else {
                                    stringResource(R.string.torbox_web_add)
                                },
                                color = if (confirming) KBTextLo else KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.rating_cancel),
                            enabled = !confirming,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        TouchKBButton(
                            label = if (confirming) {
                                stringResource(R.string.torbox_web_adding)
                            } else {
                                stringResource(R.string.torbox_web_add)
                            },
                            enabled = !confirming,
                            modifier = Modifier.weight(1f),
                            onClick = onConfirm
                        )
                    }
                }
            }
        }
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play)) {
                body()
            }
        } else {
            TouchKBDialogPanel(title = stringResource(R.string.settings_add_cached_torrents_to_torbox_on_play)) {
                body()
            }
        }
    }
}

@Composable
private fun TorBoxAddDialogHost(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit
) {
    if (FormFactor.isTv) {
        Dialog(onDismissRequest = onDismissRequest) { content() }
    } else {
        TouchDialogHost(onDismissRequest = onDismissRequest) { content() }
    }
}

/**
 * E6: confirm a title-only / low-confidence cloud match with the matched
 * filename before playing. Exact identity matches skip this dialog. Copy reuses
 * the existing TorBox Cloud row title, Cancel and Play strings (zero strings).
 */
@Composable
internal fun WrongEpisodeConfirmDialog(
    declaredLabel: String,
    requestedLabel: String,
    fileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    TorBoxAddDialogHost(onDismissRequest = onDismiss) {
        val body: @Composable () -> Unit = {
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = stringResource(
                            R.string.streams_wrong_episode_confirm_body,
                            declaredLabel,
                            requestedLabel
                        ),
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (fileName.isNotBlank()) {
                        Text(
                            text = maskCredentialText(fileName),
                            color = KBTextLo,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.rating_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.picker_play),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.rating_cancel),
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        TouchKBButton(
                            label = stringResource(R.string.picker_play),
                            modifier = Modifier.weight(1f),
                            onClick = onConfirm
                        )
                    }
                }
            }
        }
        val title = stringResource(R.string.streams_wrong_episode_confirm_title)
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = title) { body() }
        } else {
            TouchKBDialogPanel(title = title) { body() }
        }
    }
}

@Composable
internal fun TorBoxCloudConfirmDialog(
    fileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    TorBoxAddDialogHost(onDismissRequest = onDismiss) {
        var expandedName by remember(fileName) { mutableStateOf(false) }
        val shownName = if (expandedName) fileName else maskCredentialText(fileName)
        val body: @Composable () -> Unit = {
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                        .pointerInput(fileName) {
                            detectTapGestures(onLongPress = { expandedName = !expandedName })
                        }
                        .semantics { contentDescription = fileName }
                ) {
                    Text(
                        text = shownName,
                        color = KBTextHi,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expandedName) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    if (FormFactor.isTv) {
                        KBCard(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.rating_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.picker_play),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.rating_cancel),
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        TouchKBButton(
                            label = stringResource(R.string.picker_play),
                            modifier = Modifier.weight(1f),
                            onClick = onConfirm
                        )
                    }
                }
            }
        }
        val title = stringResource(R.string.streams_torbox_cloud_row)
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = title) { body() }
        } else {
            TouchKBDialogPanel(title = title) { body() }
        }
    }
}
