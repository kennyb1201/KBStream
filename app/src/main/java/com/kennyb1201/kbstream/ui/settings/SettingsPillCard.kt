package com.kennyb1201.kbstream.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.theme.KBFocusCard
import com.kennyb1201.kbstream.ui.theme.KBShapePill

/**
 * The one focus wrapper for Settings' capsule choice pills.
 *
 * `PillChip` is a picture, not a focus target, so the wrapping card owns focus,
 * glow, scale and long-press. That card must draw its ring and plate as a
 * capsule too, or the D-pad focus ring shows square card corners around the
 * round pill. Shape lives here once rather than on every call site.
 */
@Composable
internal fun SettingsPillCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    focusedScale: Float = KBFocusCard,
    content: @Composable () -> Unit
) {
    KBCard(
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        focusedScale = focusedScale,
        shape = KBShapePill
    ) {
        content()
    }
}
