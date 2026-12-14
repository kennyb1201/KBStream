package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kennyb1201.kbstream.data.addon.AddonManager
import com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.components.touch.KBButton
import com.kennyb1201.kbstream.ui.components.touch.KBCard
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The Autoplay add-ons checklist (spec 2026-12-14, F1).
 *
 * One surface for both pages: the TV's dialog and the phone's sheet are the same
 * panel, drawn with the shared touch components, because the choice and its
 * wording must not drift between the two. The rows are the installed ENABLED
 * stream add-ons only - an add-on that offers no stream cannot be auto-picked,
 * so offering it here would be a checkbox with nothing behind it.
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

    Dialog(onDismissRequest = onDismiss) {
        SettingsModalHold()
        KBDialogPanel(title = "Autoplay add-ons", width = 620.dp) {
            Text(
                text = "Which add-ons auto-play may ask. All is the default. Add-ons " +
                    "left out here still appear in the source list, and you can pick " +
                    "them by hand there.",
                color = KBTextLo,
                style = MaterialTheme.typography.bodySmall
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(top = 12.dp)
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                AutoplayAddonRow(
                    label = "All add-ons",
                    detail = "Every installed stream add-on, including ones added later.",
                    ticked = !selection.isCustom,
                    onPress = { write(AutoplayAddonPool.withMaster(rowKeys, on = !selection.isCustom)) }
                )
                addons.forEach { addon ->
                    val key = AutoplayAddonPool.keyOf(addon.manifestUrl)
                    AutoplayAddonRow(
                        label = addon.displayName,
                        detail = if (selection.isCustom) {
                            if (key in ticked) "Asked by autoplay" else "Not asked by autoplay"
                        } else {
                            "Asked by autoplay"
                        },
                        ticked = key in ticked,
                        onPress = {
                            write(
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
                    Text(
                        text = "No installed add-on offers sources yet. Install one under " +
                            "Manage Add-ons, and it joins autoplay by itself while this " +
                            "stays on All.",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Text(
                text = "Unticking the last add-on switches back to All: autoplay always " +
                    "has a pool to ask.",
                color = KBTextLo,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 12.dp)
            )
            Row(modifier = Modifier.padding(top = 8.dp)) {
                KBButton(label = "DONE", onClick = onDismiss)
            }
        }
    }
}

/** One tickable row: the label, what it means, and its state. */
@Composable
private fun AutoplayAddonRow(
    label: String,
    detail: String,
    ticked: Boolean,
    onPress: () -> Unit
) {
    KBCard(onClick = onPress, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
            Text(
                text = if (ticked) "\u2713 ON" else "OFF",
                color = if (ticked) KBAccent else KBTextLo,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
