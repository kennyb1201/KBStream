package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.theme.KBTextLo

/**
 * Floating phone scrollbar: a slim pill thumb near the right edge.
 *
 * Drawn in the scroll container's own draw phase so it needs no extra layout
 * node and never takes touch or focus. Hidden when the content fits.
 */
fun Modifier.mobileScrollbar(
    state: LazyListState,
    color: Color = KBTextLo.copy(alpha = 0.35f)
): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total <= 0 || visible.isEmpty()) return@drawWithContent
    val first = visible.first().index
    val last = visible.last().index
    val visibleCount = last - first + 1
    if (visibleCount >= total) return@drawWithContent
    val track = (size.height - 16.dp.toPx()).coerceAtLeast(1f)
    val thumb = (track * visibleCount / total).coerceAtLeast(24.dp.toPx())
    val maxFirst = (total - visibleCount).coerceAtLeast(1)
    val top = 8.dp.toPx() + (track - thumb) * (first.toFloat() / maxFirst)
    drawThumb(color, top, thumb)
}

fun Modifier.mobileScrollbar(
    state: LazyGridState,
    color: Color = KBTextLo.copy(alpha = 0.35f)
): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total <= 0 || visible.isEmpty()) return@drawWithContent
    val first = visible.first().index
    val last = visible.last().index
    val visibleCount = last - first + 1
    if (visibleCount >= total) return@drawWithContent
    val track = (size.height - 16.dp.toPx()).coerceAtLeast(1f)
    val thumb = (track * visibleCount / total).coerceAtLeast(24.dp.toPx())
    val maxFirst = (total - visibleCount).coerceAtLeast(1)
    val top = 8.dp.toPx() + (track - thumb) * (first.toFloat() / maxFirst)
    drawThumb(color, top, thumb)
}

fun Modifier.mobileScrollbar(
    state: ScrollState,
    color: Color = KBTextLo.copy(alpha = 0.35f)
): Modifier = drawWithContent {
    drawContent()
    if (state.maxValue <= 0) return@drawWithContent
    val track = (size.height - 16.dp.toPx()).coerceAtLeast(1f)
    val viewport = size.height.toFloat()
    val content = viewport + state.maxValue
    val thumb = (track * viewport / content).coerceAtLeast(24.dp.toPx())
    val top = 8.dp.toPx() + (track - thumb) * (state.value.toFloat() / state.maxValue)
    drawThumb(color, top, thumb)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawThumb(
    color: Color,
    top: Float,
    thumbHeight: Float
) {
    val width = 4.dp.toPx()
    val x = size.width - 6.dp.toPx() - width
    drawRoundRect(
        color = color,
        topLeft = Offset(x, top),
        size = Size(width, thumbHeight),
        cornerRadius = CornerRadius(width / 2f, width / 2f)
    )
}
