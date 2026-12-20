package com.kennyb1201.kbstream.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.tmdb.TmdbWatchProviderEntry
import com.kennyb1201.kbstream.data.tmdb.WatchProviders
import com.kennyb1201.kbstream.data.tmdb.mergedLogoEntries
import com.kennyb1201.kbstream.data.tmdb.tmdbImage
import com.kennyb1201.kbstream.data.tmdb.watchProviderClusterGroup
import com.kennyb1201.kbstream.ui.components.rememberLogoRequest
import com.kennyb1201.kbstream.ui.theme.KBHairline
import com.kennyb1201.kbstream.ui.theme.KBPillSurface
import com.kennyb1201.kbstream.ui.theme.KBShapePill
import com.kennyb1201.kbstream.ui.theme.KBShapeSmall
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo

private val WatchProviderTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.78f),
    offset = Offset(0f, 1.5f),
    blurRadius = 5f
)

/** Phone cluster width cap: 4 logos + tail fit, attribution wraps beneath. */
internal val WatchProvidersPhoneClusterMaxWidth = 176.dp

/**
 * The Detail hero's top-right watch-provider cluster (spec 2026-12-17, F1/F3).
 *
 * Logos only - no heading, no category labels, no provider names, no container
 * box. Stream logos come first, then rent-only, then buy-only; trim has already
 * deduped the categories, and [watchProviderClusterGroup] caps the merged list
 * at the TV or phone limit with an exact `+N` tail.
 *
 * Everything here is display-only: no tap target, no key stop, no semantics
 * action. The JustWatch attribution is mandatory plain text under the logo row
 * and is equally display-only. A soft shadow (not a scrim or background panel)
 * is the only readability treatment on bright backdrops.
 */
@Composable
internal fun WatchProvidersCluster(
    providers: WatchProviders,
    maxLogos: Int,
    logoSize: Dp,
    modifier: Modifier = Modifier
) {
    val merged = remember(providers) { providers.mergedLogoEntries() }
    if (merged.isEmpty()) return
    val group = remember(merged, maxLogos) {
        watchProviderClusterGroup(providers, maxLogos)
    }
    var appeared by remember(providers) { mutableStateOf(false) }
    LaunchedEffect(providers) {
        appeared = true
    }
    val fade by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "watch-provider-cluster-fade"
    )
    Column(
        modifier = modifier.graphicsLayer { alpha = fade },
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            group.logos.forEach { provider ->
                WatchProviderLogo(provider = provider, logoSize = logoSize)
            }
            if (group.more > 0) {
                Text(
                    text = stringResource(R.string.watch_providers_more, group.more),
                    color = KBTextHi,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(KBShapePill)
                        .background(KBPillSurface)
                        .border(1.dp, KBHairline, KBShapePill)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
        Text(
            text = stringResource(
                R.string.watch_providers_attribution,
                providers.region
            ),
            color = KBTextLo,
            style = MaterialTheme.typography.labelSmall.copy(
                shadow = WatchProviderTextShadow
            ),
            textAlign = TextAlign.End
        )
    }
}

/** One display-only brand tile with no container background and no padding box. */
@Composable
private fun WatchProviderLogo(
    provider: TmdbWatchProviderEntry,
    logoSize: Dp
) {
    val name = provider.providerName.orEmpty()
    val logoUrl = tmdbImage(provider.logoPath, "w92")
    if (logoUrl != null) {
        val context = LocalContext.current
        AsyncImage(
            model = rememberLogoRequest(
                context = context,
                url = logoUrl,
                slotWidthDp = logoSize.value,
                slotHeightDp = logoSize.value,
                crossfadeMs = 180
            ),
            contentDescription = name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(logoSize)
                .shadow(6.dp, KBShapeSmall, clip = false)
                .clip(KBShapeSmall)
        )
    } else {
        Box(
            modifier = Modifier
                .size(logoSize)
                .clip(CircleShape)
                .background(KBPillSurface)
                .border(1.dp, KBHairline, CircleShape)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.take(1).uppercase(),
                color = KBTextHi,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
