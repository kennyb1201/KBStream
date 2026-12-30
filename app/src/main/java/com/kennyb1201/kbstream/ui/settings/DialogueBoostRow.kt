package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.player.PlayerAudioTuning
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * The dialogue boost as a level rather than a set of choices.
 *
 * It used to be three pills - Off / Low / High - which is a poor fit for a knob
 * whose whole job is "a bit more, no, a bit less": the viewer hears the right
 * amount and has to pick the nearest of three. The pads step one level at a
 * time over [PlayerAudioTuning.DIALOGUE_MAX], and the level itself is what the
 * row shows, so the value on screen is the value being heard.
 *
 * The chips are passed in by the caller rather than drawn here: this is the
 * settings screen's own PillChip, and its call sites are the only place that can
 * reach it. This file exists for the same reason [EndPanelPointRow] does -
 * SettingsScreen.kt is past the point where this project's tooling can edit it
 * in place, so a row added there would have to be written as a second definition
 * of a pill that has to look like every other one on the screen.
 *
 * The players' own panels offer the same control with one extra step at the
 * bottom, "Global", which hands the level back to this setting for that title.
 */
@Composable
internal fun DialogueBoostRow(
    level: Int,
    onLevelChange: (Int) -> Unit,
    chip: @Composable (label: String, selected: Boolean) -> Unit
) {
    val kidsGate = LocalSettingsKidsGate.current
    val searchEntry = SettingsSearchIndex.entryForLabel("Dialogue Boost")
    val changeLevel: (Int) -> Unit = { next ->
        if (kidsGate != null) {
            kidsGate.gate(searchEntry?.key) { onLevelChange(next) }
        } else {
            onLevelChange(next)
        }
    }
    Text(
        text = stringResource(R.string.dialogue_boost_label),
        color = KBTextHi,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .searchAnchor(searchEntry)
            .padding(bottom = 4.dp)
    )
    val atMin = stringResource(R.string.settings_stepper_at_minimum)
    val atMax = stringResource(R.string.settings_stepper_at_maximum)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (level > 0) {
            SettingsPillCard(
                onClick = { changeLevel((level - 1).coerceAtLeast(0)) }
            ) {
                chip(stringResource(R.string.symbol_minus), false)
            }
        } else {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = atMin
                    disabled()
                }
            ) {
                chip(stringResource(R.string.symbol_minus), false)
            }
        }
        Text(
            text = PlayerAudioTuning.dialogueLevelText(level),
            color = KBTextHi,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .width(96.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    if (level <= 0) {
                        stateDescription = atMin
                    } else if (level >= PlayerAudioTuning.DIALOGUE_MAX) {
                        stateDescription = atMax
                    }
                }
        )
        if (level < PlayerAudioTuning.DIALOGUE_MAX) {
            SettingsPillCard(
                onClick = {
                    changeLevel((level + 1).coerceAtMost(PlayerAudioTuning.DIALOGUE_MAX))
                }
            ) {
                chip(stringResource(R.string.symbol_plus), false)
            }
        } else {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = atMax
                    disabled()
                }
            ) {
                chip(stringResource(R.string.symbol_plus), false)
            }
        }
    }
    Text(
        text = stringResource(R.string.dialogue_boost_caption),
        color = KBTextLo,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 4.dp)
    )
}
