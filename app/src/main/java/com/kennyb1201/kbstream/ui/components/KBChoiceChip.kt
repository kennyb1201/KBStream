package com.kennyb1201.kbstream.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * One choice chip for both form factors: raised pill, 0.18/0.35 selected
 * wash and border, reserved dot slot (no width shift), focus ring invariant.
 *
 * The default [KBShapePill] is the wrap-content choice chip. A full-width
 * dialog/list row passes [KBShapeRow] plus a fillMaxWidth modifier: the clip,
 * fill and border all follow [shape], and the label takes the remaining width
 * with an ellipsis so a long app or catalog name stays on one bounded row.
 */
@Composable
fun KBChoiceChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    shape: Shape = KBShapePill
) {
    var focused by remember { mutableStateOf(false) }
    val rowPlate = shape != KBShapePill
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        targetValue = if (focused && !reducedMotion) 1.05f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150),
        label = "kbChoiceChipScale"
    )
    val interactive = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (onClick != null) {
                Modifier
                    .onFocusChanged { focused = it.isFocused }
                    .focusable(enabled = enabled)
                    .clickable(
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = onClick
                    )
            } else {
                Modifier
            }
        )
        .semantics {
            this.selected = selected
            if (!enabled) disabled()
        }
        .heightIn(min = 44.dp)
        .clip(shape)
        .background(
            when {
                selected -> KBAccent.copy(alpha = 0.18f)
                else -> KBSurfaceRaised.copy(alpha = 0.82f)
            },
            shape
        )
        .border(
            if (focused) 2.dp else 1.dp,
            when {
                focused -> KBAccent
                selected -> KBAccent.copy(alpha = 0.35f)
                else -> KBTextLo.copy(alpha = 0.18f)
            },
            shape
        )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = interactive.padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (enabled) KBTextHi else KBTextLo,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (rowPlate) Modifier.weight(1f) else Modifier
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(6.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(KBAccent, CircleShape)
                )
            }
        }
    }
}
