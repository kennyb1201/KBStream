package com.kennyb1201.kbstream.ui.settings

import com.kennyb1201.kbstream.ui.components.showPillToast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.debrid.TorBoxClient
import com.kennyb1201.kbstream.data.debrid.TorBoxManageRules
import com.kennyb1201.kbstream.data.debrid.TorBoxWebRules
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteIdentity
import com.kennyb1201.kbstream.data.debrid.TorBoxWriteResult
import com.kennyb1201.kbstream.data.reporting.TorBoxDiagnostics
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.KBPasteChip as TvKBPasteChip
import com.kennyb1201.kbstream.ui.components.KBTextField as TvKBTextField
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBPasteChip as TouchKBPasteChip
import com.kennyb1201.kbstream.ui.components.touch.KBTextField as TouchKBTextField
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBDangerHi
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import kotlinx.coroutines.launch

/**
 * The one-field dialog for adding a TorBox web download (spec F2).
 *
 * Shared by TV and phone: TV gets the D-pad-reachable field and on-screen
 * keyboard, phone gets one-tap paste. The link is never logged or put in
 * diagnostics. Add is one explicit POST with no automatic retry.
 */
@Composable
internal fun TorBoxAddWebDownloadDialog(
    onDismiss: () -> Unit,
    onAdded: () -> Unit
) {
    TorBoxKidsDoorGate {
        TorBoxAddWebDownloadDialogContent(onDismiss = onDismiss, onAdded = onAdded)
    }
}

@Composable
private fun TorBoxAddWebDownloadDialogContent(
    onDismiss: () -> Unit,
    onAdded: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<String?>(null) }
    var patterns by remember { mutableStateOf<List<String>?>(null) }
    var linkRevealed by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        // F1: slow-TV focus landing discipline (600-frame safety bound).
        if (FormFactor.isTv) {
            var attempts = 0
            while (attempts < ADD_WEB_FOCUS_MAX_ATTEMPTS) {
                withFrameNanos { }
                attempts++
                if (runCatching { cancelFocus.requestFocus() }.getOrDefault(false)) break
            }
        }
        patterns = TorBoxClient.webHosterPatterns(context)
    }

    val valid = TorBoxWebRules.isValidUrl(link)
    val matched = patterns?.let { TorBoxWebRules.matchesHoster(it, link) }
    val hosterWarning = if (valid && matched == false) TorBoxWebRules.HOSTER_WARNING else null
    val updateLink: (String) -> Unit = { raw ->
        link = raw
        refusal = if (TorBoxWebRules.isOverlong(raw)) {
            TorBoxWebRules.refusalMessage("LINK_TOO_LONG")
        } else {
            null
        }
    }

    val add: () -> Unit = {
        if (TorBoxWebRules.isOverlong(link)) {
            refusal = TorBoxWebRules.refusalMessage("LINK_TOO_LONG")
        } else if (valid && !adding) {
            adding = true
            refusal = null
            val clean = link.trim()
            val identity = TorBoxWriteIdentity.capture(context)
            scope.launch {
                val hosters = patterns ?: TorBoxClient.webHosterPatterns(context)
                patterns = hosters
                val matchFlag = TorBoxWebRules.diagnosticsMatch(hosters, clean)
                when (val result = TorBoxClient.createWebDownload(context, clean, identity)) {
                    is TorBoxWriteResult.Ok -> {
                        TorBoxDiagnostics.webdl(add = "ok", hosterMatch = matchFlag)
                        showPillToast(
                            context,
                            TorBoxWebRules.SUCCESS_MESSAGE,
                            long = true
                        )
                        adding = false
                        onAdded()
                    }
                    is TorBoxWriteResult.Refused -> {
                        TorBoxDiagnostics.webdl(
                            add = "refused:${TorBoxManageRules.sanitizeCode(result.code)}",
                            hosterMatch = matchFlag
                        )
                        refusal = TorBoxWebRules.refusalMessage(
                            result.code,
                            result.existingName
                        )
                        adding = false
                    }
                    TorBoxWriteResult.Unknown -> {
                        // G3: 5xx/IO after accept may have landed; re-check and
                        // name the item instead of inviting a duplicate.
                        val landed = TorBoxClient.recheckWebPresence(context, clean)
                        TorBoxDiagnostics.webdl(
                            add = if (landed != null) "unknown-present" else "unknown",
                            hosterMatch = matchFlag
                        )
                        refusal = if (landed != null) {
                            TorBoxWebRules.unconfirmedMessage(landed.name)
                        } else {
                            TorBoxWebRules.TIMEOUT_MESSAGE
                        }
                        adding = false
                    }
                }
            }
        }
    }

    TorBoxAddWebDialogHost(onDismissRequest = { if (!adding) onDismiss() }) {
        SettingsModalHold()
        val content: @Composable () -> Unit = {
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = TorBoxWebRules.HINT,
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (FormFactor.isTv) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            TvKBTextField(
                                value = link,
                                onValueChange = updateLink,
                                placeholder = stringResource(R.string.torbox_web_link_placeholder),
                                visualTransformation = if (linkRevealed) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keepFocusOnDone = true,
                                closeKeyboardOnBlur = true,
                                focusRequester = fieldFocus,
                                modifier = Modifier.weight(1f)
                            )
                            TvKBPasteChip(
                                onPaste = { updateLink(it.trim()) },
                                backToField = fieldFocus
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            KBCard(onClick = { linkRevealed = !linkRevealed }) {
                                Text(
                                    text = stringResource(
                                        if (linkRevealed) R.string.guide_hide else R.string.settings_show
                                    ),
                                    color = KBTextHi,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            TouchKBTextField(
                                value = link,
                                onValueChange = updateLink,
                                placeholder = stringResource(R.string.torbox_web_link_placeholder),
                                visualTransformation = if (linkRevealed) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                onClear = { updateLink("") },
                                modifier = Modifier.weight(1f)
                            )
                            TouchKBPasteChip(onPaste = { updateLink(it.trim()) })
                        }
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            TouchKBButton(
                                label = stringResource(
                                    if (linkRevealed) R.string.guide_hide else R.string.settings_show
                                ),
                                onClick = { linkRevealed = !linkRevealed }
                            )
                        }
                    }
                    hosterWarning?.let { warning ->
                        Text(
                            text = warning,
                            color = KBTextLo,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    refusal?.let { line ->
                        Text(
                            text = line,
                            color = KBDangerHi,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(top = 4.dp)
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
                            onClick = { if (!adding) onDismiss() },
                            modifier = Modifier.weight(1f).focusRequester(cancelFocus)
                        ) {
                            Text(
                                text = stringResource(R.string.torbox_web_cancel),
                                color = KBTextHi,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        KBCard(
                            onClick = add,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
                            Text(
                                text = if (adding) {
                                    stringResource(R.string.torbox_web_adding)
                                } else {
                                    stringResource(R.string.torbox_web_add)
                                },
                                color = if (valid && !adding) KBAccentText else KBTextLo,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    } else {
                        TouchKBButton(
                            label = stringResource(R.string.torbox_web_cancel),
                            enabled = !adding,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                        TouchKBButton(
                            label = if (adding) {
                                stringResource(R.string.torbox_web_adding)
                            } else {
                                stringResource(R.string.torbox_web_add)
                            },
                            enabled = valid && !adding,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            onClick = add
                        )
                    }
                }
            }
        }
        if (FormFactor.isTv) {
            TvKBDialogPanel(title = TorBoxWebRules.ROW_LABEL) { content() }
        } else {
            TouchKBDialogPanel(title = TorBoxWebRules.ROW_LABEL) { content() }
        }
    }
}

@Composable
private fun TorBoxAddWebDialogHost(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit
) {
    if (FormFactor.isTv) {
        Dialog(onDismissRequest = onDismissRequest) { content() }
    } else {
        TouchDialogHost(onDismissRequest = onDismissRequest) { content() }
    }
}

private const val ADD_WEB_FOCUS_MAX_ATTEMPTS = 600
