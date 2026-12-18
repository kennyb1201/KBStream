package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBDanger
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSuccess
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/** One non-interactive badge pill: raised wash, hairline, optional dot. */
@Composable
fun KBBadgePill(
    text: String,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    contentColor: Color = KBTextHi,
    solid: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(
                if (solid) KBSurfaceRaised.copy(alpha = 0.92f)
                else KBSurfaceRaised.copy(alpha = 0.72f),
                KBShapePill
            )
            .border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** Semantic badge tones for count/time/live/upcoming states. */
object KBBadgeTone {
    val Neutral = KBTextLo
    val Accent: Color get() = KBAccent
    val Success = KBSuccess
    val Danger = KBDanger
}
