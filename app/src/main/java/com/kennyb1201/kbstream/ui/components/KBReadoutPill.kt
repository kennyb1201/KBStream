package com.kennyb1201.kbstream.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.theme.KBAccent
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill

/**
 * A device code, fingerprint or pairing PIN on its own pill plate.
 *
 * These readouts used to sit as bare text straight on the screen, so a code
 * had no edge of its own beside a QR panel or a paragraph. The pill uses the
 * shared translucent pill surface and hairline, keeps the caller's style and
 * letter spacing unchanged, and forces tabular numerals so a countdown or a
 * code does not shift width as its digits change.
 */
@Composable
fun KBReadoutPill(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = KBAccent,
    style: TextStyle = MaterialTheme.typography.headlineSmall,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null
) {
    Text(
        text = text,
        color = color,
        style = style.copy(fontFeatureSettings = "tnum"),
        letterSpacing = letterSpacing,
        textAlign = textAlign,
        modifier = modifier
            .clip(KBShapePill)
            .background(KBPillSurface, KBShapePill)
            .border(1.dp, KBHairline, KBShapePill)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    )
}
