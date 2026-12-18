package com.kennyb1201.kbstream.ui.components.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kennyb1201.kbstream.ui.components.KBSpinner
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBSurfaceRaised

/**
 * Batch J (spec 2026-12-18): the phone's one pull-to-refresh wrapper.
 *
 * The screen's own refresh callback stays the only reload implementation; this
 * only arms at the top of the scroll child and shows the pill spinner. A pull
 * while a refresh is already in flight is a no-op.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhonePullRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tick = rememberKBHapticTick()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            if (!isRefreshing) {
                tick()
                onRefresh()
            }
        },
        modifier = modifier,
        indicator = {
            if (isRefreshing) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .clip(KBShapePill)
                        .background(KBSurfaceRaised)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    KBSpinner()
                }
            }
        },
        content = content
    )
}
