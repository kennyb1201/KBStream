package com.kennyb1201.kbstream.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kennyb1201.kbstream.FormFactor
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.ui.components.PosterBorder
import com.kennyb1201.kbstream.ui.components.PosterEdge
import com.kennyb1201.kbstream.ui.components.PosterSize
import com.kennyb1201.kbstream.ui.components.landscapeTileHeight
import com.kennyb1201.kbstream.ui.components.landscapeTileWidth
import com.kennyb1201.kbstream.ui.player.SubtitleOverlayStyle
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import kotlinx.coroutines.launch

/**
 * Preview frames are capped in height (Batch E1): ~200dp on TV, ~160dp on
 * phone, width derived from the 16:9 ratio and centred. Both controls and the
 * whole frame stay co-visible in the viewport; the size/border/edge choices are
 * all drawn inside this frame without clipping.
 */
/**
 * Height of either preview frame. Landscape phones have little vertical room:
 * the frame shrinks to a bounded fraction of the viewport so the frame and its
 * controls stay co-visible instead of pushing the pane off-screen.
 */
internal fun previewFrameHeightDp(isTv: Boolean, screenHeightDp: Int): Float {
    val cap = if (isTv) 200f else 160f
    val viewportCap = if (screenHeightDp > 0) screenHeightDp * 0.34f else cap
    return minOf(cap, viewportCap).coerceAtLeast(96f)
}

@Composable
private fun previewFrameHeight(): Dp {
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    return previewFrameHeightDp(FormFactor.isTv, screenHeightDp).dp
}

private fun previewFrameWidth(height: Dp): Dp = height * (16f / 9f)

internal data class PosterPreviewTileSize(val widthDp: Float, val heightDp: Float)

/**
 * The poster/landscape candidate's drawn size inside the preview frame.
 *
 * Landscape tiles keep the same width ratio as the real card and a 16:9 height,
 * and both shapes are scaled relative to the LARGE tile so S/M/L stay visibly
 * distinct while fitting above the caption reserve.
 */
internal fun posterPreviewTileSize(
    posterWidthDp: Float,
    posterHeightDp: Float,
    landscape: Boolean,
    availableHeightDp: Float
): PosterPreviewTileSize {
    val baseWidth = if (landscape) {
        landscapeTileWidth(posterWidthDp.dp).value
    } else {
        posterWidthDp
    }
    val baseHeight = if (landscape) {
        landscapeTileHeight(posterWidthDp.dp).value
    } else {
        posterHeightDp
    }
    val largestHeight = if (landscape) {
        landscapeTileHeight(PosterSize.LARGE.width).value
    } else {
        PosterSize.LARGE.height.value
    }
    val scale = (availableHeightDp / largestHeight.coerceAtLeast(1f)).coerceIn(0.3f, 0.9f)
    return PosterPreviewTileSize(baseWidth * scale, baseHeight * scale)
}

/**
 * The preview's text size in sp, expressed against the preview frame rather
 * than the device screen. An explicit player size is an sp step on the full
 * player surface, so the same relative fraction of the preview frame is
 * `exoTextSp(size) * frameHeight / screenHeight`; the untouched default uses
 * the shared frame fraction directly. Font scale is part of the default's
 * sp conversion, so it is divided out there too.
 */
internal fun subtitlePreviewFontSizeSp(
    size: Int,
    sizeIsDefault: Boolean,
    frameHeightDp: Float,
    screenHeightDp: Float,
    fontScale: Float
): Float {
    if (frameHeightDp <= 0f || fontScale <= 0f) {
        return SubtitleOverlayStyle.exoTextSp(size)
    }
    if (sizeIsDefault) {
        return frameHeightDp * SubtitleOverlayStyle.DEFAULT_TEXT_SIZE_FRACTION / fontScale
    }
    if (screenHeightDp <= 0f) return SubtitleOverlayStyle.exoTextSp(size)
    return SubtitleOverlayStyle.exoTextSp(size) * frameHeightDp / screenHeightDp
}

/** TV focus stop (Batch E3): focusing the frame brings the WHOLE frame into view. */
@Composable
private fun Modifier.previewFocusStop(enabled: Boolean): Modifier {
    if (!enabled) return this
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    return this
        .bringIntoViewRequester(bringIntoView)
        .onFocusChanged { state ->
            if (state.isFocused) {
                scope.launch { bringIntoView.bringIntoView() }
            }
        }
        .focusable()
}

/**
 * Batch I2 / E1: live preview of every subtitle style control over a sample
 * frame. Shared by the TV and phone Subtitles panes so both surfaces show the
 * same result before playback. TV and phone both make the frame a focus stop
 * so D-pad focus or touch keeps long two-line dialogue readable in view (E3).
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
    modifier: Modifier = Modifier,
    focusable: Boolean = false,
    sizeIsDefault: Boolean = true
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
    // Clean outline: thin semi-transparent black edge, minimal soft shadow.
    val shadow = when (edge) {
        SubtitleOverlayStyle.EDGE_OUTLINE ->
            Shadow(Color(SubtitleOverlayStyle.OUTLINE_COLOR), Offset(0f, 0f), blurRadius = 3f)
        SubtitleOverlayStyle.EDGE_SHADOW ->
            Shadow(Color(SubtitleOverlayStyle.SOFT_SHADOW_COLOR), Offset(0f, 1f), blurRadius = 2f)
        else -> null
    }
    val frameHeight = previewFrameHeight()
    val frameWidth = previewFrameWidth(frameHeight)
    // The live sample uses the same relative default height as both players,
    // so the preview matches the photo on TV and phone instead of showing a
    // fixed thumbnail-only font size. Explicit size choices still scale it.
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.toFloat()
    val fontSize = subtitlePreviewFontSizeSp(
        size = size,
        sizeIsDefault = sizeIsDefault,
        frameHeightDp = frameHeight.value,
        screenHeightDp = screenHeightDp,
        fontScale = density.fontScale
    ).sp
    val fontWeight = if (typeface == SubtitleOverlayStyle.DEFAULT_TYPEFACE) {
        FontWeight.Bold
    } else {
        FontWeight.Normal
    }
    val alignment = when (position) {
        SubtitleOverlayStyle.POSITION_HIGH -> Alignment.TopCenter
        SubtitleOverlayStyle.POSITION_MID -> Alignment.Center
        else -> Alignment.BottomCenter
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = frameWidth)
                .fillMaxWidth()
                .previewFocusStop(focusable)
                .aspectRatio(16f / 9f)
                .clip(KBShapeRow)
                .background(
                    // Bright scene: white subtitles and the thin dark outline
                    // can be compared against the dark scene used in playback.
                    Brush.verticalGradient(
                        listOf(Color(0xFFBFD9EA), Color(0xFFF6E7C8))
                    )
                )
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            PreviewFrameLabel(label, Color(0xFF26384A))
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
                    fontWeight = fontWeight,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        shadow = shadow,
                        lineHeight = (fontSize.value * 1.20f).sp
                    ),
                    modifier = Modifier
                        .align(alignment)
                        .background(bgColor, KBShapeSmall)
                        .padding(horizontal = if (background == 0) 2.dp else 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Batch F6/I6/E2: poster appearance live preview. Draws the REAL bundled sample
 * poster, the actual sample title/year/rating values under it (never the toggle
 * names), and the live poster size / border / edge / landscape shape on the
 * tile. All toggles off is a deliberate bare sample poster. On TV the frame is
 * a focus stop (E3) so the entire capped frame is brought into view, with the
 * controls co-visible; on phone it is passive and scrolls with the pane.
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
    modifier: Modifier = Modifier,
    focusable: Boolean = false
) {
    val label = stringResource(R.string.settings_subtitle_preview)
    val sampleTitle = stringResource(R.string.settings_poster_preview_sample_title)
    val sampleYear = stringResource(R.string.settings_poster_preview_sample_year)
    val sampleRating = stringResource(R.string.settings_poster_preview_sample_rating)
    val metaCaption = listOfNotNull(
        sampleYear.takeIf { year },
        sampleRating.takeIf { rating }
    ).joinToString(" \u00b7 ")
    val hasCaption = title || metaCaption.isNotEmpty()
    val size = PosterSize.fromPref(posterSize.toLong())
    val shape = PosterEdge.fromStored(posterEdge).shape()
    val border = PosterBorder.fromStored(posterBorder)
    val frameHeight = previewFrameHeight()
    val frameWidth = previewFrameWidth(frameHeight)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = frameWidth)
                .fillMaxWidth()
                .previewFocusStop(focusable)
                .aspectRatio(16f / 9f)
                .clip(KBShapeRow)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF20324A), Color(0xFF0B111A))
                    )
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            PreviewFrameLabel(label)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                // Geometry is derived from the frame's own height (no fixed
                // tile numbers that could clip): the caption is reserved under
                // the tile, and S/M/L scale relative to the LARGE tile so the
                // three sizes stay visibly distinct while all fit.
                val captionReserve = if (hasCaption) 34.dp else 0.dp
                val available = (maxHeight - captionReserve).coerceAtLeast(24.dp)
                val geometry = posterPreviewTileSize(
                    posterWidthDp = size.width.value,
                    posterHeightDp = size.height.value,
                    landscape = landscape,
                    availableHeightDp = available.value
                )
                val tileWidth = geometry.widthDp.dp
                val tileHeight = geometry.heightDp.dp
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(tileWidth)
                ) {
                    Box(
                        modifier = Modifier
                            .width(tileWidth)
                            .height(tileHeight)
                            .clip(shape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF2B4564), Color(0xFF0B111A))
                                )
                            )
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
                    ) {
                        Image(
                            painter = painterResource(R.drawable.sample_poster_art),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (hasCaption) {
                        Spacer(modifier = Modifier.height(3.dp))
                        if (title) {
                            Text(
                                text = sampleTitle,
                                color = Color(0xFFDCE7F5),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (metaCaption.isNotEmpty()) {
                            Text(
                                text = metaCaption,
                                color = Color(0xFF9FB3C8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PreviewFrameLabel(label: String, color: Color = Color(0xFF9FB3C8)) {
    Text(
        text = label,
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.TopStart)
    )
}
