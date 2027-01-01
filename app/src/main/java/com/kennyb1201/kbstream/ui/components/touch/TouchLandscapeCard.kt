package com.kennyb1201.kbstream.ui.components.touch

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.ui.components.KBCustomAction
import com.kennyb1201.kbstream.ui.components.imageOverrideLogoUrl
import com.kennyb1201.kbstream.ui.components.isFanartBannerUrl
import com.kennyb1201.kbstream.ui.components.rememberImageOverridePaths

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kennyb1201.kbstream.ui.components.BrandMarkImage
import com.kennyb1201.kbstream.ui.components.WatchedCheckBadge
import com.kennyb1201.kbstream.ui.components.WatchedEyeBadge
import com.kennyb1201.kbstream.ui.components.posterEdgeShape
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.components.LocalPosterTileEyeBadgeEnabled
import com.kennyb1201.kbstream.ui.components.posterTileRevision
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.InterFamily

/**
 * The touch twin of `ui/components/LandscapeCard.kt`: a 16:9 backdrop with a
 * clearlogo (or its title) in the bottom-left corner.
 *
 * The corner logo keeps the TV treatment, including `BrandMarkImage`'s
 * whitening rule: a black wordmark on this near-black corner is unreadable, a
 * coloured or already-light one is drawn as the artist made it, and a mark
 * that cannot be drawn at all hands the corner back to the plain title. That
 * logic is form-factor neutral, so it is reused rather than re-derived - the
 * whole point of the touch twins being new *files* is that the parts that are
 * not about input stay shared.
 *
 * [rank] draws the "Top … Today" numeral in the top-left, scaled to the card
 * the same way, over the same shadow; it is labelled for a screen reader
 * rather than left as a stray digit. The only TV-only affordance dropped is
 * the focus marquee on the corner title - on touch there is no focus to follow,
 * so a long title simply ellipsizes.
 */
@Composable
fun LandscapeCard(
    backdropUrl: String?,
    logoUrl: String?,
    fallbackTitle: String?,
    contentDescription: String?,
    isWatched: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    semanticsActions: List<KBCustomAction> = emptyList(),
    isPartiallyWatched: Boolean = false,
    rank: Int? = null,
    /**
     * Reported when [backdropUrl] fails to load, so a caller whose still was a
     * first attempt can fall back to art it resolves itself (see [CarriedArt]).
     * The card's own behaviour is unchanged by it: it still draws its title in
     * place of the failed still. Same hook as the television twin's, so the
     * phone's pinned rail can make the same fallback the TV rail does.
     */
    onBackdropError: ((Throwable?) -> Unit)? = null,
    /** The resolver's baked verdict: suppress the corner when the art is baked. */
    bakedTitle: Boolean = false,
    /** Raw title id for the user's logo override (corner clearlogo slot). */
    logoOverrideId: String? = null,
    /** Width the caller already knows, avoiding a SubcomposeLayout per tile. */
    cardWidth: Dp? = null
) {
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    val density = LocalDensity.current
    var hasError by remember(backdropUrl) { mutableStateOf(false) }

    // Round 2 C2: hoisted by PosterTileHost, no prefs read on this card path.
    val syncedRevision = posterTileRevision()
    val hostEyeBadge = LocalPosterTileEyeBadgeEnabled.current
    val eyeBadgeEnabled = remember(syncedRevision, hostEyeBadge) {
        hostEyeBadge ?: AppPreferences.getPosterPartialWatchBadge(context)
    }
    val showEyeBadge = isPartiallyWatched && eyeBadgeEnabled

    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    val overridePaths = rememberImageOverridePaths()
    // Fit ONLY for a wide Fanart banner; a 16:9 thumb is cropped like TMDB art.
    val fitBanner = isFanartBannerUrl(backdropUrl)
    val logo = if (logoOverrideId != null) {
        imageOverrideLogoUrl(
            paths = overridePaths,
            tmdbId = ImageOverrides.tmdbIdOf(logoOverrideId),
            fallbackUrl = logoUrl?.takeIf { it.isNotBlank() }
        )
    } else {
        logoUrl?.takeIf { it.isNotBlank() }
    }
    val showLogo = !bakedTitle && logo != null && !logoFailed
    var logoPainted by remember(logoUrl) { mutableStateOf(false) }
    // The title until the art paints, and the title alone when there is no
    // usable art at all - the same handover the TV card makes, without a fade.
    val showTitle = !bakedTitle && (!showLogo || !logoPainted)
    val scrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                KBVoid.copy(alpha = 0.85f)
            )
        )
    }

    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        semanticsActions = semanticsActions,
        shape = posterEdgeShape()
    ) {
        // Batch E (fifth sweep): the rail already knows each card's width;
        // taking it removes a SubcomposeLayout from every touch landscape tile.
        // The KBCard wrapper paints the one Poster Border for this tile
        // (Batch E5); drawing it here too made two borders when On.
        CardSurface(knownWidth = cardWidth, modifier = Modifier
            .fillMaxSize()
            .background(KBSurface)
        ) { boxWidth ->
            // Same scaling as TV: a 210dp rail card draws a ~28dp logo, clamped
            // so the widest row does not grow a wordmark past the corner.
            val logoHeight = (boxWidth * 0.135f).coerceIn(22.dp, 32.dp)
            val logoMaxWidth = boxWidth * 0.68f
            val boxWidthPx = with(density) { boxWidth.roundToPx() }
            val boxHeightPx = with(density) { (boxWidth * 9f / 16f).roundToPx() }

            val effectiveUrl = backdropUrl?.takeIf { it.isNotBlank() }

            if (!effectiveUrl.isNullOrBlank() && !hasError) {
                AsyncImage(
                    model = remember(effectiveUrl, boxWidthPx, boxHeightPx) {
                        ImageRequest.Builder(context)
                            .data(effectiveUrl)
                            .apply {
                                if (boxWidthPx > 0 && boxHeightPx > 0) {
                                    size(boxWidthPx, boxHeightPx)
                                }
                            }
                            .crossfade(false)
                            .build()
                    },
                    contentDescription = contentDescription,
                    contentScale = if (fitBanner) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = { state ->
                        hasError = true
                        onBackdropError?.invoke(state.result.throwable)
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = contentDescription ?: fallbackTitle ?: "No Image",
                        color = KBTextLo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3
                    )
                }
            }

            // Readability scrim behind the logo/title corner.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(scrimBrush)
            )

            if (rank != null) {
                val rankSize = with(density) {
                    (boxWidth * 0.22f).coerceIn(26.dp, 48.dp).toSp()
                }
                Text(
                    text = rank.toString(),
                    color = KBTextHi,
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = rankSize,
                    style = TextStyle(
                        shadow = Shadow(
                            color = KBVoid,
                            offset = Offset(2f, 2f),
                            blurRadius = 12f
                        )
                    ),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 4.dp)
                        // `this` is load-bearing: the composable's own
                        // contentDescription parameter is in scope here and
                        // would otherwise be the thing being assigned to.
                        .clearAndSetSemantics {
                            this.contentDescription = kbResources.getString(R.string.app_rank_1_value, rank.toString())
                        }
                )
            }

            if (showLogo) {
                BrandMarkImage(
                    url = logo,
                    contentDescription = fallbackTitle?.takeIf { it.isNotBlank() },
                    onDrawn = { logoPainted = true },
                    onUnusable = { logoFailed = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = 6.dp)
                        .height(logoHeight)
                        .widthIn(max = logoMaxWidth)
                )
            }

            if (showTitle && !fallbackTitle.isNullOrBlank()) {
                Text(
                    text = fallbackTitle,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = 6.dp)
                )
            }

            if (isWatched) {
                WatchedCheckBadge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                )
            } else if (showEyeBadge) {
                WatchedEyeBadge(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                )
            }
        }
    }
}

@Composable
private fun CardSurface(
    knownWidth: Dp?,
    modifier: Modifier,
    content: @Composable BoxScope.(width: Dp) -> Unit
) {
    if (knownWidth != null) {
        Box(modifier) { content(knownWidth) }
    } else {
        BoxWithConstraints(modifier) { content(maxWidth) }
    }
}
