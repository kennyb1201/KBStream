package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.images.ImageOverrides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kennyb1201.kbstream.data.reporting.ComposeChurn
import com.kennyb1201.kbstream.data.settings.AppPreferences
import com.kennyb1201.kbstream.ui.theme.KBSurface
import com.kennyb1201.kbstream.ui.theme.KBTextHi
import com.kennyb1201.kbstream.ui.theme.KBTextLo
import com.kennyb1201.kbstream.ui.theme.KBVoid
import com.kennyb1201.kbstream.ui.theme.InterFamily

/**
 * Landscape (16:9) rail card for the Home "Landscape Cards" toggle: a
 * backdrop image with no title text and a small clearlogo in the bottom-
 * left corner. Falls back to a small plain-text title in the same corner
 * when no clearlogo is available, and to centered text when the image
 * itself is missing — mirroring PosterCard's degradation ladder.
 * Focus treatment (border/glow/scale) comes from KBCard, identical to
 * PosterCard, so the two card shapes mix cleanly in the D-pad order.
 *
 * [rank] is the pinned "Top ... Today" numbering: the card's position in a row
 * that is a standing rather than a browse order. Those rows are served TMDB
 * artwork, which carries no number (see `LandscapeArtRequest.tmdbOnly`), so the
 * number is drawn here — top-left, the one corner the logo, the title and the
 * watched badge do not already own.
 *
 * The corner clearlogo is drawn through [BrandMarkImage], not as a plain image.
 * A clearlogo is a wordmark on transparency, and many are drawn in BLACK ink for
 * a light background: dropped onto this card's near-black corner they rendered
 * as a smudge nobody could read (field report, 2026-10-18). [BrandMarkImage]
 * samples the mark once and whitens a dark, colorless one, leaving colored and
 * already-light marks exactly as the artist drew them, and reports a mark it
 * cannot draw at all (a blank plate, artwork that never arrives) so the card
 * falls back to the corner title instead of an empty slot.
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
     * place of the failed still.
     */
    onBackdropError: ((Throwable?) -> Unit)? = null,
    /**
     * The title's own Detail identity, for Spotlight's panel pills - the same
     * contract [PosterCard] carries, so a landscape rail's card expands into the
     * same panel.
     */
    spotlightId: String? = null,
    spotlightType: String? = null,
    /**
     * Whether this card may ever expand into Spotlight's preview panel - the
     * same contract and the same reason as [PosterCard]'s (expand is catalog
     * only, spec 2026-11-12 F1).
     */
    spotlightExpandable: Boolean = true,
    /** The row's air date, when the card is an episode's (the panel's meta line). */
    airDate: String? = null,
    /**
     * The artwork request size in PIXELS, when the caller knows the drawn box
     * exactly (2026-11-26, art-decode audit) - the same contract
     * [PosterCard.requestWidthPx] carries, and the reason is the same: the tile
     * warm and the card's request must agree on URL *and* size. Zero keeps the
     * old behaviour (Coil resolves the size from the laid-out constraints).
     */
    requestWidthPx: Int = 0,
    requestHeightPx: Int = 0,
    /**
     * The card's own width, when the caller knows it - the rail that sizes its
     * cards from [HomeRailMetrics] does.
     *
     * Only the corner logo and the rank are sized from it (a fraction of the
     * card's width), and that used to be measured with `BoxWithConstraints` - a
     * SubcomposeLayout, so one subcomposition and one extra measure pass per
     * tile. On the field box a walk composes about a card per frame (the 0.9.651
     * paste: `frame: home-walk uiAnimP50=13ms` with
     * `churn landscape=168 ... kbcard=135` over 226 frames), so the per-card
     * measure is the frame. Given the width, [CardSurface] uses a plain `Box` and
     * the subcomposition never happens; `null` keeps the old measurement exactly
     * for the surfaces that size their cards from their own constraints. Null
     * rather than `Dp.Unspecified`: that value is NaN-backed, and a `!=` against
     * it is the kind of comparison that reads fine and answers false.
     */
    cardWidth: Dp? = null,
    /**
     * True when the artwork already carries its own title treatment (Fanart
     * banner/thumb). The corner logo/title are suppressed so branding is not
     * drawn twice, and the art is letterboxed rather than cropped through its
     * baked title.
     */
    artHasBakedTitle: Boolean = false,
    /** Raw title id for the user's logo override (corner clearlogo slot). */
    logoOverrideId: String? = null
) {
    // Walk diagnostics: the landscape twin of PosterCard's count (see
    // ComposeChurn) - the rail's own card shape.
    ComposeChurn.note("landscape")
    val context = LocalContext.current
    val kbResources = androidx.compose.ui.platform.LocalResources.current
    var hasError by remember(backdropUrl) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Drives the fallback-title marquee at the bottom of the card. The card
    // itself is focusable, so the tile's own focus state is enough here —
    // nothing has to be threaded down from the rail.

    // Settings toggle: the eye badge (started-but-not-finished shows) can be
    // switched off app-wide; the completed checkmark is always unaffected.
    //
    // Keyed on the sync revision, the same way [PosterCard] reads it: the toggle
    // is a SYNCED pref, so a landscape tile already on screen has to lose (or
    // gain) its eye when the other TV flips it rather than at the next rebuild
    // (see [PrefsPayloadApplier.revision]).
    val syncedRevision = posterTileRevision()
    // Read unconditionally: a `remember` behind `&&` is a CONDITIONAL call, and
    // Compose's slot table is positional - the call would be skipped on the
    // cards that are not partially watched, shifting every slot after it.
    val eyeBadgeEnabled = remember(syncedRevision) {
        AppPreferences.getPosterPartialWatchBadge(context)
    }
    val showEyeBadge = isPartiallyWatched && eyeBadgeEnabled
    // Logo URL present but unloadable (dead TMDB path, CDN 404), or a mark that
    // cannot be drawn on this surface at all (see BrandMarkImage): fall back to
    // the plain title text instead of a silent blank corner.
    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    val overridePaths = rememberImageOverridePaths()
    val bakedTitle = artHasBakedTitle || isFanartArtworkUrl(backdropUrl)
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
    // ...and a logo URL that exists but has not LOADED is not art on screen
    // either. The corner used to go blank for as long as the fetch took, which
    // on a rail of cards is the same blank corner the 404 above was fixed for -
    // and the same bug the pre-playback splash had (a title that is missing and
    // then there on the next pass, because that one is a cache hit).
    var logoPainted by remember(logoUrl) { mutableStateOf(false) }
    // What the corner shows: the title until the art has painted, and the
    // title alone when there is no usable art at all. No fade on the handover,
    // unlike the splash's - this composes once per card in a rail and the swap
    // lands in a single frame, because these requests do not crossfade.
    val showTitle = !bakedTitle && (!showLogo || !logoPainted)

    // Spotlight's card preview (spec 2026-11-12, F6a2).
    //
    // This was the LIVE cause of "no cards expand with 2s set": with Landscape
    // Posters (or Home Landscape Cards) on, every Home rail draws THIS card
    // instead of PosterCard - and until it reported, no card on Home could set a
    // snapshot, so the dwell never started on any rail at all. It now reports
    // exactly as PosterCard does, and hands over its backdrop as the panel's
    // still, because that is the art it actually draws.
    //
    // Null on Modern and on every surface that is not a Home rail: the card then
    // reports nothing and behaves exactly as it always has.
    val spotlightFocus = com.kennyb1201.kbstream.ui.home.LocalSpotlightCardFocus.current
    // F5 of the 2026-11-14 scrolling spec, the same change PosterCard carries:
    // the bounds are measured on every layout into a PLAIN field, not Compose
    // state, and read once - when the card takes focus. Writing state here
    // invalidated every card in a scrolling rail on every frame.
    val spotlightBounds = remember { CardBoundsHolder() }
    // The card's own node, so the panel's pills can send UP back to it.
    val spotlightCardRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val spotlightModifier =
        if (spotlightFocus == null || !spotlightExpandable) {
            Modifier
        } else {
            Modifier
                .focusRequester(spotlightCardRequester)
                .onGloballyPositioned { coordinates ->
                    spotlightBounds.rect = coordinates.boundsInRoot()
                }
                .onFocusChanged { state ->
                    if (state.isFocused) {
                        spotlightFocus.cardRequester = spotlightCardRequester
                        spotlightFocus.updateBounds(spotlightBounds.rect)
                    }
                    // The card's own node, so a blur that arrives after the
                    // next card took focus cannot clear that card's hold
                    // (2026-12-05).
                    spotlightFocus.onCardFocus(state.isFocused, spotlightCardRequester) {
                        com.kennyb1201.kbstream.ui.home.SpotlightCardSnapshot(
                            title = contentDescription ?: fallbackTitle,
                            id = spotlightId,
                            type = spotlightType,
                            stillUrl = backdropUrl,
                            isWatched = isWatched,
                            isPartiallyWatched = isPartiallyWatched,
                            airDate = airDate,
                            bounds = spotlightBounds.rect
                        )
                    }
                }
        }

    KBCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.then(spotlightModifier).onFocusChanged { focused = it.hasFocus },
        semanticsActions = semanticsActions,
        shape = posterEdgeShape()
    ) {
        // The scrim is a pure function of KBVoid; rebuilding the Brush plus its
        // colour list per tile recomposition is allocation in the default-card
        // path.
        val scrimBrush = remember(KBVoid) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    KBVoid.copy(alpha = 0.85f)
                )
            )
        }
        CardSurface(
            knownWidth = cardWidth,
            modifier = Modifier
                .fillMaxSize()
                .background(KBSurface)
                // Same faint poster edge the tiles draw, so the two card
                // shapes mix cleanly in a rail.
                .then(posterBorderModifier())
        ) { boxWidth ->
            // Corner logo scales with the card (210dp-wide rails -> ~28dp
            // logo) instead of the old fixed 20dp that read as tiny.
            val logoHeight = (boxWidth * 0.135f).coerceIn(22.dp, 32.dp)
            val logoMaxWidth = boxWidth * 0.68f

            val effectiveUrl =
                backdropUrl?.takeIf { it.isNotBlank() }

            if (!effectiveUrl.isNullOrBlank() && !hasError) {
                AsyncImage(
                    model = remember(effectiveUrl, requestWidthPx, requestHeightPx) {
                        ImageRequest.Builder(context)
                            .data(effectiveUrl)
                            .crossfade(false)
                            .apply {
                                if (requestWidthPx > 0 && requestHeightPx > 0) {
                                    size(requestWidthPx, requestHeightPx)
                                }
                            }
                            .build()
                    },
                    contentDescription = contentDescription,
                    // Banners are wide (~5.4:1) and carry baked-in titles:
                    // fit the full width and letterbox over the card surface
                    // instead of crop-filling through the title.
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
                        text = contentDescription
                            ?: fallbackTitle
                            ?: "No Image",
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

            // The rank, on a row that is a standing ("Top Movies Today").
            // Scaled to the card rather than fixed, so the numeral reads the
            // same on a 210dp Home rail and on a wider row; and over a shadow,
            // because it lands on whatever a backdrop happens to be - a white
            // numeral on a bright sky is not a numeral anyone can read.
            //
            // 0.22 rather than the original 0.26: it is a label on the
            // artwork, not a headline, and at 0.26 a 210dp rail drew it ~55dp
            // tall, which read as the latter and competed with the backdrop it
            // sits on. The bounds move with it so the scaling still holds from
            // the narrowest rail to the widest row.
            if (rank != null) {
                val rankSize = with(LocalDensity.current) {
                    (boxWidth * 0.22f).coerceIn(26.dp, 48.dp).toSp()
                }
                Text(
                    text = rank.toString(),
                    color = KBTextHi,
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = rankSize,
                    style = remember(KBVoid) {
                        TextStyle(
                            shadow = Shadow(
                                color = KBVoid,
                                offset = Offset(2f, 2f),
                                blurRadius = 12f
                            )
                        )
                    },
                    // Artwork, like the clearlogo beside it, but this one is
                    // information: labeled rather than left as a stray digit.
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

            if (showLogo && logo != null) {
                // Artwork, like the clearlogo it draws, but this one is drawn for
                // THIS surface: a black wordmark is whitened rather than left
                // unreadable on the card's dark corner (see BrandMarkImage).
                BrandMarkImage(
                    url = logo,
                    // The corner clearlogo is artwork, not text; give it the
                    // title it stands in for so it is not an unlabeled image.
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

            // The corner title, in the same slot as the logo: the no-logo and
            // dead-logo case, which is where it always was, plus the load the
            // logo has not finished (see showTitle).
            if (showTitle && !fallbackTitle.isNullOrBlank()) {
                // The on-card title slot, like every other card title: this was
                // the last card title still written at a 13sp literal, a size
                // the type scale does not have.
                Text(
                    text = fallbackTitle,
                    color = KBTextHi,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = 6.dp)
                        .kbFocusMarquee(focused, LocalMarqueeSettled.current)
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

/**
 * The card's layout box, with the width its corner logo and rank are sized from.
 *
 * `BoxWithConstraints` is a SubcomposeLayout: it defers the body into a
 * subcomposition and measures it again. That is fine once; in a rail it is once
 * per tile, and in a glide the field box spends its frame on exactly that one
 * tile (see the `cardWidth` note on [LandscapeCard]).
 */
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
