package com.kennyb1201.kbstream.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.R

/**
 * Batch E2: the visible tail of a paginated catalog rail.
 *
 * LOADING and END are intentionally NOT focusable and not clickable, so the
 * D-pad passes straight through and nothing traps focus. Only FAILED is a
 * focus stop, with a visible TV focus ring, and it retries the same page.
 */
@Composable
internal fun RailTailIndicator(
    tail: RailPageTail,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 180.dp,
    cardHeight: Dp = 120.dp
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val base = modifier
        .width(cardWidth)
        .height(cardHeight)
        .clip(shape)
        .background(Color.White.copy(alpha = 0.06f))
    val boxModifier = if (tail == RailPageTail.FAILED) {
        base
            .onFocusChanged { focused = it.isFocused }
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.25f),
                shape = shape
            )
            .clickable(onClick = onRetry)
    } else {
        base
    }
    Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
        val text = when (tail) {
            RailPageTail.LOADING -> stringResource(R.string.search_loading_more)
            RailPageTail.FAILED -> stringResource(R.string.home_couldnt_load_more_press_to_retry)
            RailPageTail.END -> stringResource(R.string.home_catalog_end)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            modifier = Modifier.width(cardWidth - 24.dp)
        )
    }
}
