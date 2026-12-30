package com.kennyb1201.kbstream.ui.settings

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.components.KBButton as TvKBButton
import com.kennyb1201.kbstream.ui.components.KBCard as TvKBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel as TvKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBCard as TouchKBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.TouchDialogHost
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBAccentText
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.kbDialogPlate

/**
 * The Autoplay add-ons checklist (spec 2026-12-14, F1).
 *
 * One surface for both pages, in two form factors: the TV draws it on the TV
 * components - focusable cards with the shared ring, lift and glow - and the
 * phone on the touch twins, exactly as [TorBoxCloudListDialog] does. It was one
 * surface drawn with the TOUCH components on both, which is the field report:
 * on a TV the rows were `combinedClickable` plates with a press scale and no
 * focus behaviour at all, so the D-pad could not land on an add-on or on DONE,
 * and nothing was ever lit.
 *
 * The rows are the installed ENABLED stream add-ons only - an add-on that offers
 * no stream cannot be auto-picked, so offering it here would be a checkbox with
 * nothing behind it.
 *
 * Semantics, all from [AutoplayAddonPool] (pure, and tested there):
 *  - the master row is All, and it is ON by default;
 *  - turning it off keeps every row ticked as Custom, so the viewer unticks what
 *    they do not want instead of building the list up from nothing;
 *  - the LAST untick goes back to All, and the caption says so - autoplay that
 *    may ask nothing would leave a press with no source at all;
 *  - identity is the install (manifest URL), so renames never move a tick.
 *
 * Every change is written immediately, so the dialog needs no Save: a viewer who
 * backs out has still made the choice they can see.
 */
@Composable
internal fun AutoplayAddonsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tv = FormFactor.isTv
    val activeProfile = com.kennyb1201.kbstream.data.sync.ProfileManager.activeProfile
        .collectAsStateWithLifecycle().value
    val addonsHidden = com.kennyb1201.kbstream.data.addon.AddonsGuard.hidden(activeProfile)
    if (addonsHidden ||
        com.kennyb1201.kbstream.data.addon.AddonsGuard.viewOnly(activeProfile)
    ) {
        val hiddenContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .kbDialogPlate()
                    .padding(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.autoplay_addons_title),
                    color = KBAccentText,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = stringResource(
                        if (addonsHidden) R.string.profile_edit_parent_pin_needed
                        else R.string.addons_view_only_banner
                    ),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (tv) {
                    TvKBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.padding(top = 14.dp),
                        onClick = onDismiss
                    )
                } else {
                    TouchKBButton(
                        label = stringResource(R.string.action_cancel),
                        modifier = Modifier.padding(top = 14.dp),
                        onClick = onDismiss
                    )
                }
            }
        }
        if (tv) {
            Dialog(onDismissRequest = onDismiss) { hiddenContent() }
        } else {
            TouchDialogHost(onDismissRequest = onDismiss) { hiddenContent() }
        }
        return
    }
    val manager = remember { AddonManager.getInstance(context) }
    // Read once, so the list cannot change under a press (an add-on's manifest
    // refresh during the dialog would otherwise move a row mid-tap).
    val addons: List<InstalledAddon> = remember {
        runCatching {
            manager.getEnabledAddons().filter { it.resources.contains("stream") }
        }.getOrDefault(emptyList())
    }
    val rowKeys = remember(addons) { addons.map { AutoplayAddonPool.keyOf(it.manifestUrl) } }
    // Seeded on open, NOT keyed on the sync revision: a pull that landed while
    // the checklist is open would otherwise re-tick rows under the viewer's
    // finger, mid-choice. The panel writes every press straight to the pref, and
    // the row that opened it re-reads on close, so the next visit shows the
    // truth - including a value that arrived from another device.
    var selection by remember {
        mutableStateOf(AppPreferences.autoplayAddonSelection(context))
    }
    val ticked = AutoplayAddonPool.tickedRows(selection, rowKeys)

    fun write(next: AutoplayAddonPool.Selection) {
        selection = next.normalised()
        AppPreferences.setAutoplayAddonSelection(context, selection)
    }

    // The D-pad's entry point: the master row, so a press on open lands on the
    // control that governs every row below it (F1).
    val masterFocus = remember { FocusRequester() }

    val dialogContent: @Composable () -> Unit = {
        // The landing effect runs INSIDE the dialog's own composition, and it
        // retries until the request LANDS rather than counting a few frames
        // (the TorBox review dialog's pattern, 2026-12-13). Window focus is
        // handed over by the window manager, not by composition: on a slow TV
        // the first attempts can fail while the dialog window is still not
        // focused, and a short budget then leaves the whole panel unlit with
        // the D-pad driving the screen behind the scrim. The dialog's own
        // lifetime is the bound.
        if (tv) {
            LaunchedEffect(masterFocus) {
                var attempts = 0
                while (attempts < AUTOPLAY_FOCUS_MAX_ATTEMPTS) {
                    withFrameNanos { }
                    attempts++
                    if (runCatching { masterFocus.requestFocus() }.getOrDefault(false)) {
                        Log.i(AUTOPLAY_TAG, "master row took focus after $attempts frame(s)")
                        return@LaunchedEffect
                    }
                }
                Log.w(AUTOPLAY_TAG, "master row never took focus in $attempts frames")
            }
        }
        SettingsModalHold()
        if (tv) {
            TvKBDialogPanel(title = stringResource(R.string.autoplay_addons_title), width = 620.dp) {
                AutoplayAddonsBody(
                    tv = true,
                    addons = addons,
                    rowKeys = rowKeys,
                    selection = selection,
                    ticked = ticked,
                    masterFocus = masterFocus,
                    onWrite = ::write,
                    onDismiss = onDismiss
                )
            }
        } else {
            TouchKBDialogPanel(
                title = stringResource(R.string.autoplay_addons_title),
                width = 620.dp
            ) {
                AutoplayAddonsBody(
                    tv = false,
                    addons = addons,
                    rowKeys = rowKeys,
                    selection = selection,
                    ticked = ticked,
                    masterFocus = masterFocus,
                    onWrite = ::write,
                    onDismiss = onDismiss
                )
            }
        }
    }
    if (tv) {
        Dialog(onDismissRequest = onDismiss) { dialogContent() }
    } else {
        TouchDialogHost(onDismissRequest = onDismiss) { dialogContent() }
    }
}

/**
 * The panel's content, shared by the two form factors.
 *
 * [tv] selects the components and nothing else: the words, the order, the rule
 * that decides a tick and the write on every press are the same on both, because
 * a TV and a phone must not be able to disagree about what autoplay may ask.
 *
 * The list is a [LazyColumn] capped against the room the panel has, so a viewer
 * with many add-ons scrolls instead of pushing DONE out of the dialog - and on a
 * TV, focus moving down the rows scrolls them into view, which is the D-pad's
 * own "scroll follows focus".
 */
@Composable
internal fun ColumnScope.AutoplayAddonsBody(
    tv: Boolean,
    addons: List<InstalledAddon>,
    rowKeys: List<String>,
    selection: AutoplayAddonPool.Selection,
    ticked: Set<String>,
    masterFocus: FocusRequester,
    onWrite: (AutoplayAddonPool.Selection) -> Unit,
    onDismiss: () -> Unit
) {
    Text(
        text = stringResource(R.string.autoplay_addons_blurb),
        color = KBTextLo,
        style = MaterialTheme.typography.bodySmall
    )
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .padding(top = 12.dp)
            .heightIn(max = 380.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = AUTOPLAY_MASTER_KEY) {
            AutoplayAddonRow(
                tv = tv,
                label = stringResource(R.string.autoplay_addons_all),
                detail = stringResource(R.string.autoplay_addons_all_detail),
                ticked = !selection.isCustom,
                focus = if (tv) masterFocus else null,
                onPress = { onWrite(AutoplayAddonPool.withMaster(rowKeys, on = !selection.isCustom)) }
            )
        }
        // Keyed through the pool's own [AutoplayAddonPool.keyOf], not the raw
        // manifest URL (audit 2026-12-15): the tick rule trims the URL, so two
        // installs that differ only by whitespace are ONE key to the rule and
        // would have been two keys here - which LazyColumn refuses with a
        // duplicate-key crash.
        items(addons, key = { AUTOPLAY_ROW_PREFIX + AutoplayAddonPool.keyOf(it.manifestUrl) }) { addon ->
            val key = AutoplayAddonPool.keyOf(addon.manifestUrl)
            AutoplayAddonRow(
                tv = tv,
                label = addon.displayName,
                detail = if (selection.isCustom) {
                    if (key in ticked) {
                        stringResource(R.string.autoplay_addons_asked)
                    } else {
                        stringResource(R.string.autoplay_addons_not_asked)
                    }
                } else {
                    stringResource(R.string.autoplay_addons_asked)
                },
                ticked = key in ticked,
                focus = null,
                onPress = {
                    onWrite(
                        AutoplayAddonPool.withRow(
                            selection = selection,
                            rowKeys = rowKeys,
                            key = key,
                            ticked = key !in ticked
                        )
                    )
                }
            )
        }
        if (addons.isEmpty()) {
            item(key = AUTOPLAY_EMPTY_KEY) {
                Text(
                    text = stringResource(R.string.autoplay_addons_empty),
                    color = KBTextLo,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
    Text(
        text = stringResource(R.string.autoplay_addons_footer),
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 12.dp)
    )
    Row(modifier = Modifier.padding(top = 8.dp)) {
        if (tv) {
            TvKBButton(label = stringResource(R.string.action_done), onClick = onDismiss)
        } else {
            TouchKBButton(label = stringResource(R.string.action_done), onClick = onDismiss)
        }
    }
}

/**
 * One tickable row: the label, what it means, and its state.
 *
 * On TV the row is a [TvKBCard]: the same focus surface every other TV row in
 * the app uses, so it lights with the shared ring, lifts with the shared scale
 * and takes OK as a press. [focus] is the landing target the caller hands the
 * master row. The touch twin has neither, because there is no D-pad to land.
 *
 * On TV the tick is drawn inside a raised plate, which is the same background,
 * shape and padding a Settings row's own content uses - so the row a viewer
 * focuses reads as one bar. The phone keeps the plain card it shipped with: no
 * focus bar exists there to match.
 */
@Composable
private fun AutoplayAddonRow(
    tv: Boolean,
    label: String,
    detail: String,
    ticked: Boolean,
    focus: FocusRequester?,
    onPress: () -> Unit
) {
    val content: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (tv) {
                        Modifier
                            .background(KBSurfaceRaised, KBShapeSmall)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = KBTextHi,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = detail,
                    color = KBTextLo,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            if (ticked) {
                androidx.compose.material3.Icon(
                    imageVector = androidx.compose.material.icons.Icons.Filled.Check,
                    contentDescription = stringResource(R.string.autoplay_addons_on),
                    tint = KBAccentText,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                androidx.compose.material3.Icon(
                    imageVector = androidx.compose.material.icons.Icons.Filled.Close,
                    contentDescription = stringResource(R.string.autoplay_addons_off),
                    tint = KBTextLo,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
    if (tv) {
        TvKBCard(
            onClick = onPress,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
        ) {
            content()
        }
    } else {
        TouchKBCard(onClick = onPress, modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * The log tag a TV focus regression is looked for under.
 *
 * Internal because the return trip logs under it too ([SettingsScreen]'s focus
 * return, audit of the 2026-12-14 spec, item 4): a paste must show both halves
 * of the hand-over, in and back.
 */
internal const val AUTOPLAY_TAG = "AUTOPLAY_ADDONS"

/**
 * Logs the settings page's return trip failing to take focus back.
 *
 * The call sits in [SettingsScreen], but the log does not: that file holds
 * every API key, and its contract is that it never logs at all. The line is
 * kept here so a paste can still tell a return that landed from one that did
 * not (audit of the 2026-12-14 spec, item 4).
 */
internal fun logAutoplayFocusReturnMiss(attempts: Int) {
    Log.w(AUTOPLAY_TAG, "the Autoplay Add-ons row never took focus back in $attempts frames")
}

/**
 * How many frames the landing effect may try before it gives up.
 *
 * Generous on purpose: the bound that matters is the dialog's own lifetime (the
 * effect is cancelled with it), and a slow box can take a while to hand the new
 * window focus. 600 frames is ~10 s at 60 Hz.
 */
private const val AUTOPLAY_FOCUS_MAX_ATTEMPTS = 600

/** The list's stable keys: the master row, one per install, and the empty note. */
private const val AUTOPLAY_MASTER_KEY = "autoplay-master"
private const val AUTOPLAY_EMPTY_KEY = "autoplay-empty"
private const val AUTOPLAY_ROW_PREFIX = "autoplay-row:"
