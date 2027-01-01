package com.kennyb1201.kbstream.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kennyb1201.kbstream.data.fanart.fanartBigPreviewUrl
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository

/**
 * The viewer's image choices, as [ImageOverrides] publishes them: `"<tmdbId>:<type>:<screen>"`
 * -> the chosen `file_path`.
 *
 * Every surface that draws a title's own art reads the choices through here, so
 * a choice written by the Media row's long press repaints the surface on the
 * next frame wherever it is - a rail, a hero, the streams screen - with no
 * plumbing between the two. The read is a mirror of one small table, not a
 * query per card (see [ImageOverrides.paths]).
 *
 * Calling this also starts the mirror's load for the active profile if it has
 * not run yet (see [ImageOverrides.ensureLoaded]), which is why a screen only
 * has to remember the paths to get them.
 */
@Composable
internal fun rememberImageOverridePaths(): Map<String, String> {
    // Hoisted by [PosterTileHost] for the whole shell: a rail used to create one
    // collector (and one ensureLoaded LaunchedEffect) PER TILE for the same
    // map. The fallback keeps a card composed on its own working.
    LocalPosterTileImagePaths.current?.let { return it }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ImageOverrides.ensureLoaded(context)
    }
    val paths by ImageOverrides.paths.collectAsStateWithLifecycle()
    return paths
}

/**
 * The backdrop [screen] should draw: the still the viewer chose at full
 * resolution, or [fallbackUrl] when they have chosen nothing.
 *
 * For the surfaces that fill the frame - the detail hero, the streams screen,
 * the Home hero, and the pre-playback load splash (see
 * [com.kennyb1201.kbstream.ui.components.AutoPlayLoadSplash]) - the chosen
 * still is sized to the same rung as the surface's own art after the choice,
 * so an override cannot keep a hero on the fat original download.
 */
internal fun imageOverrideBackdropUrl(
    paths: Map<String, String>,
    tmdbId: Int?,
    screen: String,
    fallbackUrl: String?,
    base: String = TmdbRepository.BACKDROP_BASE
): String? {
    // The chain, not the one surface: the still chosen for this screen, then
    // the one chosen for every screen, then the caller's own art (see
    // ImageOverrides.backdropPathFor). A surface that has never had a row of
    // its own therefore draws the all-screens still rather than TMDB's.
    val chosen = ImageOverrides.backdropPathFor(
        paths = paths,
        tmdbId = tmdbId,
        screen = screen
    )
    return chosen?.let { value ->
        ImageOverrides.fanartUrlOf(value) ?: TmdbRepository.backdropAtWidth(value, base)
    } ?: fallbackUrl
}

/**
 * The backdrop a LANDSCAPE CARD should draw, or [fallbackUrl].
 *
 * Card size rather than the full size above: a rail draws many of them at once
 * and none of them is bigger than the w780 card rung (see
 * [TmdbRepository.BACKDROP_BASE_CARD]).
 */
internal fun imageOverrideCardBackdropUrl(
    paths: Map<String, String>,
    rawId: String?,
    fallbackUrl: String?
): String? {
    val chosen = ImageOverrides.backdropPathFor(
        paths = paths,
        rawId = rawId,
        screen = ImageOverrides.SCREEN_LANDSCAPE_CARD
    )
    if (chosen != null) {
        com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.noteLandscape("override")
    }
    return chosen?.let { value ->
        ImageOverrides.fanartUrlOf(value)?.let { fanartBigPreviewUrl(it) }
            ?: TmdbRepository.cardBackdropUrl(value)
    } ?: TmdbRepository.cardBackdropUrl(fallbackUrl)
}

/**
 * Applies the viewer's landscape-card override and the poster fallback to a
 * resolver [base] verdict, returning one honest atomic answer.
 *
 * A TMDB override is clean, so the corner logo returns. A Fanart override is
 * baked, so the corner is suppressed. A poster fallback is baked too: a
 * poster/add-on fallback never draws a logo or title over its own art.
 */
internal fun landscapeCardArt(
    paths: Map<String, String>,
    rawId: String?,
    base: LandscapeArt?,
    posterUrl: String? = null,
    addonBackdrop: String? = null
): LandscapeArt {
    val addon = addonBackdrop?.takeIf { it.isNotBlank() }
    val resolved = base ?: if (addon != null) {
        LandscapeArt(
            backdropUrl = addon,
            logoUrl = null,
            baked = true,
            source = LandscapeArtSource.ADDON,
            suppressedBy = "addon"
        )
    } else {
        LandscapeArt()
    }
    val chosen = ImageOverrides.backdropPathFor(
        paths = paths,
        rawId = rawId,
        screen = ImageOverrides.SCREEN_LANDSCAPE_CARD
    )
    if (chosen != null) {
        com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry.noteLandscape("override")
        val fanart = ImageOverrides.fanartUrlOf(chosen)
        return if (fanart != null) {
            LandscapeArt(
                backdropUrl = fanartBigPreviewUrl(fanart),
                logoUrl = null,
                baked = true,
                source = LandscapeArtSource.OVERRIDE_FANART,
                suppressedBy = "override-fanart"
            )
        } else {
            val cornerLogo = resolved.logoUrl ?: resolved.cornerLogoUrl
            val cornerSource = resolved.logoSource ?: resolved.cornerLogoSource
            LandscapeArt(
                backdropUrl = TmdbRepository.cardBackdropUrl(chosen),
                logoUrl = cornerLogo,
                baked = false,
                source = LandscapeArtSource.OVERRIDE_TMDB,
                suppressedBy = null,
                logoSource = cornerSource
            ).also {
                it.cornerLogoUrl = cornerLogo
                it.cornerLogoSource = cornerSource
            }
        }
    }
    if (resolved.backdropUrl.isNullOrBlank()) {
        val poster = posterUrl?.takeIf { it.isNotBlank() }
        if (poster != null) {
            return LandscapeArt(
                backdropUrl = TmdbRepository.cardBackdropUrl(poster),
                logoUrl = null,
                baked = true,
                source = LandscapeArtSource.POSTER,
                suppressedBy = "poster"
            )
        }
    }
    return resolved
}

/**
 * The poster a card should draw, or [fallbackUrl] - one choice covers every
 * surface a title's poster appears on (see [ImageOverrides.SCREEN_POSTER]).
 */
internal fun imageOverridePosterUrl(
    paths: Map<String, String>,
    rawId: String?,
    fallbackUrl: String?,
    requestWidthPx: Int = 0
): String? {
    val chosen = ImageOverrides.pathFor(
        paths = paths,
        rawId = rawId,
        type = ImageOverrides.TYPE_POSTER,
        screen = ImageOverrides.SCREEN_POSTER
    )
    return chosen?.let { value ->
        ImageOverrides.fanartUrlOf(value)?.let { fanartBigPreviewUrl(it) }
            ?: TmdbRepository.cardPosterUrl(value, requestWidthPx)
    } ?: TmdbRepository.cardPosterUrl(fallbackUrl, requestWidthPx)
}

/**
 * The chosen logo for the header/hero/landscape corner: a user-set clearart or
 * character cutout, or null when no logo override exists. TMDB paths build the
 * sized logo URL; Fanart rows use the original transparent PNG.
 */
internal fun imageOverrideLogoUrl(
    paths: Map<String, String>,
    tmdbId: Int?,
    fallbackUrl: String?
): String? {
    val chosen = ImageOverrides.pathFor(
        paths = paths,
        tmdbId = tmdbId,
        type = ImageOverrides.TYPE_LOGO,
        screen = ImageOverrides.SCREEN_LOGO
    ) ?: return fallbackUrl
    return ImageOverrides.fanartUrlOf(chosen) ?: (TmdbRepository.LOGO_BASE + chosen)
}
