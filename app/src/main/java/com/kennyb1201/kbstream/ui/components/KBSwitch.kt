package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBVoid

/**
 * One switch picture: true pill track + circular thumb. On TV the row is the
 * focus stop (pass onCheckedChange = null); on phone the row toggles and this
 * carries the Switch semantics.
 */
@Composable
fun KBSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: ((Boolean) -> Unit)? = null
) {
    val reducedMotion = rememberReducedMotion()
    val thumbOffset = animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "kbSwitchThumb"
    )
    val semantic = if (onCheckedChange != null) {
        modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange
        )
    } else {
        // The surrounding row owns the press, but the switch still announces
        // its on/off state to TalkBack.
        modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
            if (!enabled) disabled()
        }
    }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = semantic
            .size(width = 44.dp, height = 26.dp)
            .background(
                when {
                    !enabled -> KBTextLo.copy(alpha = 0.18f)
                    checked -> KBAccent
                    else -> KBTextLo.copy(alpha = 0.35f)
                },
                KBShapePill
            )
            .border(1.dp, if (checked) KBAccent else KBHairline, KBShapePill)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset.value)
                .size(20.dp)
                .background(if (checked) KBVoid else KBTextLo.copy(alpha = 0.9f), CircleShape)
        )
    }
}
