package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.components.PosterBorder
import com.kennyb1201.kbstream.ui.components.PosterEdge
import com.kennyb1201.kbstream.ui.components.PosterSize
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth

/**
 * Batch I2: live preview of every subtitle style control over a sample frame.
 * Shared by the TV and phone Subtitles panes so both surfaces show the same
 * result before playback. It is a passive frame (no focus stop), so D-pad and
 * touch controls stay on the real pills and long sample text wraps inside it.
 */
@Composable
internal fun SubtitleStylePreview(
    size: Int,
    background: Int,
    position: Int,
    color: Int,
    edge: Int,
    opacity: Int,
    typeface: Int,
    modifier: Modifier = Modifier
) {
    val sample = stringResource(R.string.settings_subtitle_preview_sample)
    val label = stringResource(R.string.settings_subtitle_preview)
    val textColor = Color(color).copy(alpha = (opacity.coerceIn(0, 100) / 100f))
    val bgColor = when (background) {
        1 -> Color.Black.copy(alpha = 0.50f)
        2 -> Color.Black.copy(alpha = 0.90f)
        3 -> Color.Black.copy(alpha = 0.70f)
        else -> Color.Transparent
    }
    val fontFamily = when (typeface) {
        1 -> FontFamily.Serif
        2 -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val shadow = when (edge) {
        SubtitleOverlayStyle.EDGE_OUTLINE -> Shadow(Color.Black, Offset(0f, 0f), blurRadius = 6f)
        SubtitleOverlayStyle.EDGE_SHADOW -> Shadow(Color.Black, Offset(0f, 3f), blurRadius = 4f)
        else -> null
    }
    val fontSize = (SubtitleOverlayStyle.exoTextSp(size) * 1.45f).sp
    val alignment = when (position) {
        SubtitleOverlayStyle.POSITION_HIGH -> Alignment.TopCenter
        SubtitleOverlayStyle.POSITION_MID -> Alignment.Center
        else -> Alignment.BottomCenter
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(KBShapeRow)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF20324A), Color(0xFF0B111A))
                )
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        PreviewFrameLabel(label)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 4.dp)
        ) {
            Text(
                text = sample,
                color = textColor,
                fontSize = fontSize,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    shadow = shadow,
                    lineHeight = (fontSize.value * 1.25f).sp
                ),
                modifier = Modifier
                    .align(alignment)
                    .background(bgColor, KBShapeSmall)
                    .padding(horizontal = if (background == 0) 2.dp else 8.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Batch F6/I6: poster appearance preview tile. Paints the caption toggles
 * currently in state (title/year/rating) before any commit, over a tile that
 * wears the same poster edge as the card so the shape is previewed too.
 * Passive frame, like SubtitleStylePreview.
 */
@Composable
internal fun PosterCaptionPreview(
    title: Boolean,
    year: Boolean,
    rating: Boolean,
    posterSize: Int = 1,
    posterBorder: Int = 1,
    posterEdge: Int = 1,
    landscape: Boolean = false,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.settings_subtitle_preview)
    val sampleTitle = stringResource(R.string.settings_poster_titles_2)
    val sampleYear = stringResource(R.string.settings_poster_years_2)
    val sampleRating = stringResource(R.string.settings_poster_ratings)
    val caption = listOfNotNull(
        sampleTitle.takeIf { title },
        sampleYear.takeIf { year },
        sampleRating.takeIf { rating }
    ).joinToString("  ")
    val size = PosterSize.fromPref(posterSize.toLong())
    val tileWidth = (if (landscape) landscapeTileWidth(size.width) else size.width) * 0.82f
    val tileHeight = (if (landscape) landscapeTileHeight(size.width) else size.height) * 0.82f
    val shape = PosterEdge.fromStored(posterEdge).shape()
    val border = PosterBorder.fromStored(posterBorder)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(KBShapeRow)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF20324A), Color(0xFF0B111A))
                )
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        PreviewFrameLabel(label)
        Box(
            modifier = Modifier
                .padding(top = 16.dp)
                .width(tileWidth)
                .height(tileHeight)
                .clip(shape)
                .then(
                    if (border.isOn) {
                        Modifier.border(
                            width = 1.dp,
                            color = Color(0xFFDCE7F5).copy(alpha = border.alpha),
                            shape = shape
                        )
                    } else {
                        Modifier
                    }
                )
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF2B4564), Color(0xFF0B111A))
                    )
                )
        ) {
            if (caption.isNotEmpty()) {
                Text(
                    text = caption,
                    color = Color(0xFFDCE7F5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), KBShapeSmall)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BoxScope.PreviewFrameLabel(label: String) {
    Text(
        text = label,
        color = Color(0xFF9FB3C8),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.TopStart)
    )
}
