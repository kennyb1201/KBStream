package com.kennyb1201.kbstream.ui.detail

import com.kennyb1201.kbstream.data.fanart.FanartArt
import com.kennyb1201.kbstream.data.fanart.FanartImage
import com.kennyb1201.kbstream.data.fanart.fanartBigPreviewUrl
import com.kennyb1201.kbstream.data.fanart.languageRank
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tvdb.TvdbArt
import com.kennyb1201.kbstream.data.tmdb.TmdbImageAsset
import com.kennyb1201.kbstream.data.tmdb.tmdbImage

/**
 * The Media row's artwork from BOTH sources (spec 2026-11-15, fanart in the
 * Detail Media rail).
 *
 * The rail's Backdrops and Posters pages were TMDB-only: fanart.tv's bundle was
 * parsed and its logos and season posters used, but its `backgrounds` fed only
 * the full-screen backdrop fallback, and it had no poster list parsed at all.
 * This object merges what fanart does have INTO the pages TMDB already fills.
 *
 * ## The rules, which are the whole spec
 *
 * - **TMDB first, always.** Every TMDB image keeps its place and its order; the
 *   fanart entries are appended after them. Fanart never displaces, reorders or
 *   replaces a TMDB image - the same rule the clearlogo and backdrop fallbacks
 *   already follow, applied to a list instead of a single slot.
 * - **Deduped by URL.** An exact-dupe URL appears once. A near-dupe (the same
 *   picture served under two hosts) is accepted: two big images compared
 *   pixel-wise is not something a rail's card projection can afford, and the
 *   cost of being wrong is one duplicate tile.
 * - **Fail soft.** [fanart] is null for every reason at once - no key in the
 *   build, a proven miss, a failed call - and the answer is then exactly the
 *   TMDB-only pages the rail drew before. Nothing here waits, loads, or retries.
 * - **No badge, no label.** Fanart cards draw exactly like TMDB's: same card,
 *   same size, same tap. The rail has never labelled a source and this does not
 *   invent one.
 * - **Fanart cards carry a `remoteUrl` instead of `imagePath`.** TMDB's
 *   `file_path` is not a URL, so Fanart cards store their original URL and
 *   source (`fanart`); the long-press menu resolves it at card or full size
 *   (see ImageOverrides).
 * - **Card and full-size URLs.** A fanart image is 1920x1080 or larger and the
 *   card is a few hundred wide, so the card draws fanart's `bigpreview` (400px)
 *   and the fullscreen view draws the original - the same split
 *   [fanartBigPreviewUrl] exists for on the season poster.
 *
 * Pure: no Compose, no repository, no network, so the merge order is pinnable
 * from a JVM test.
 */
internal object DetailMediaArt {

    /**
     * One entry of a merged page: where it came from, and the two URLs a card
     * needs.
     *
     * [tmdbPath] is non-null only for a TMDB entry - it is what the override
     * menu stores, and its absence is what makes a fanart card offer none.
     */
    internal data class MediaArtSource(
        val tmdbPath: String?,
        val remoteUrl: String?,
        val cardUrl: String?,
        val fullUrl: String?
    ) {
        /** Stable, unique within the page: the path or the URL, never a size. */
        val identity: String
            get() = tmdbPath ?: remoteUrl.orEmpty()
    }

    /**
     * The merged Backdrops page: TMDB's backdrops in TMDB's order, then fanart's
     * `backgrounds`.
     *
     * `backgrounds4k` is deliberately NOT merged. It is full-resolution art for a
     * surface that draws the whole screen (the hero's backdrop fallback asks for
     * it explicitly - see `FanartArtRepository.backdrop(want4k = true)`), and the
     * rail draws small cards; adding it would spend a second full-size entry per
     * title to paint a tile that is already covered by the 1080p set. It is
     * consumed - by that fallback - so it is neither merged here nor dropped.
     */
    fun backdrops(
        tmdb: List<TmdbImageAsset>,
        fanart: FanartArt?,
        tvdb: TvdbArt? = null,
        title: String = "Backdrop"
    ): List<MediaCardItem> {
        val fanartUrls = fanart?.backgrounds.orEmpty().map { it.url }
        // F4: TVDB is the last rung and is used only when TMDB and Fanart both
        // have nothing for this page.
        val tvdbUrls = if (tmdb.isEmpty() && fanartUrls.isEmpty()) {
            // F16: background first, then the banner as the last rung.
            listOfNotNull(
                tvdb?.background?.takeIf { it.isNotBlank() },
                tvdb?.banner?.takeIf { it.isNotBlank() }
            )
        } else {
            emptyList()
        }
        return cards(
            sources = merge(
                tmdbPaths = tmdb.map { it.filePath },
                remoteUrls = fanartUrls + tvdbUrls,
                cardSize = BACKDROP_CARD_SIZE,
                fullSize = BACKDROP_FULL_SIZE
            ),
            idPrefix = "backdrop",
            title = title,
            portrait = false
        )
    }

    /** The merged Posters page, the same rules on the portrait page. */
    fun posters(
        tmdb: List<TmdbImageAsset>,
        fanart: FanartArt?,
        tvdb: TvdbArt? = null,
        title: String = "Poster"
    ): List<MediaCardItem> {
        val fanartUrls = fanart?.posters.orEmpty().map { it.url }
        val tvdbUrls = if (tmdb.isEmpty() && fanartUrls.isEmpty()) {
            listOfNotNull(tvdb?.poster?.takeIf { it.isNotBlank() })
        } else {
            emptyList()
        }
        return cards(
            sources = merge(
                tmdbPaths = tmdb.map { it.filePath },
                remoteUrls = fanartUrls + tvdbUrls,
                cardSize = POSTER_CARD_SIZE,
                fullSize = POSTER_FULL_SIZE
            ),
            idPrefix = "poster",
            title = title,
            portrait = true
        )
    }


    /**
     * The Banners page: Fanart banners, movie art and season banners folded
     * together, ranked English first and then likes. Season entries keep their
     * season label on the card title.
     */
    fun banners(
        fanart: FanartArt?,
        title: String = "Banner",
        movieArtReason: String = "No surface uses movie art yet"
    ): List<MediaCardItem> {
        val movieArtUrls = fanart?.movieArt.orEmpty().map { it.url }.toSet()
        return fanartCards(
            idPrefix = "banner",
            title = title,
            images = ranked(
                fanart?.banners.orEmpty() + fanart?.movieArt.orEmpty() + fanart?.seasonBanners.orEmpty()
            ),
            seasonAware = true,
            fitContained = true,
            transparent = false,
            viewOnlyReasonFor = { image ->
                if (image.url in movieArtUrls) movieArtReason else null
            }
        )
    }

    /** The Thumbs page: Fanart thumbs and season thumbs folded together. */
    fun thumbs(
        fanart: FanartArt?,
        title: String = "Thumb"
    ): List<MediaCardItem> =
        fanartCards(
            idPrefix = "thumb",
            title = title,
            images = ranked(fanart?.thumbs.orEmpty() + fanart?.seasonThumbs.orEmpty()),
            seasonAware = true,
            fitContained = true,
            transparent = false
        )

    fun clearart(
        fanart: FanartArt?,
        title: String = "Clearart"
    ): List<MediaCardItem> =
        fanartCards(
            idPrefix = "clearart",
            title = title,
            images = rankedHd(fanart?.clearart.orEmpty()),
            seasonAware = false,
            fitContained = true,
            transparent = true
        )

    fun characterArt(
        fanart: FanartArt?,
        title: String = "Character Art"
    ): List<MediaCardItem> =
        fanartCards(
            idPrefix = "character",
            title = title,
            images = ranked(fanart?.characterArt.orEmpty()),
            seasonAware = false,
            fitContained = true,
            transparent = true
        )

    fun discArt(
        fanart: FanartArt?,
        title: String = "Disc Art",
        discReason: String = "No surface uses disc art yet"
    ): List<MediaCardItem> =
        fanartCards(
            idPrefix = "disc",
            title = title,
            images = ranked(fanart?.discArt.orEmpty()),
            seasonAware = false,
            fitContained = true,
            transparent = true,
            viewOnlyReasonFor = { discReason }
        )

    private fun ranked(images: List<FanartImage>): List<FanartImage> =
        images.sortedWith(compareBy({ languageRank(it.lang) }, { -it.likes }))

    private fun rankedHd(images: List<FanartImage>): List<FanartImage> =
        images.sortedWith(compareBy({ languageRank(it.lang) }, { if (it.hd) 0 else 1 }, { -it.likes }))

    private fun fanartCards(
        idPrefix: String,
        title: String,
        images: List<FanartImage>,
        seasonAware: Boolean,
        fitContained: Boolean,
        transparent: Boolean,
        viewOnlyReasonFor: (FanartImage) -> String? = { null }
    ): List<MediaCardItem> = images.map { image ->
        val seasonLabel = if (seasonAware) {
            image.season?.takeIf { it.isNotBlank() && it != "all" }?.let { " · Season $it" }.orEmpty()
        } else {
            ""
        }
        MediaCardItem(
            id = "$idPrefix:${image.url}",
            imageUrl = fanartBigPreviewUrl(image.url),
            badge = null,
            title = title + seasonLabel,
            fullImageUrl = image.url,
            portrait = false,
            imagePath = null,
            remoteUrl = image.url,
            artSource = ImageOverrides.SOURCE_FANART,
            transparent = transparent,
            fitContained = fitContained,
            viewOnlyReason = viewOnlyReasonFor(image)
        )
    }

    /**
     * The merge itself: TMDB's entries first, in their order, then the remote
     * ones, deduped by URL.
     *
     * A blank or unbuildable TMDB path is skipped (it produces no card anyway),
     * and a remote URL that matches a TMDB entry's card or full-size URL exactly
     * is skipped - the one duplicate S5 names.
     */
    fun merge(
        tmdbPaths: List<String?>,
        remoteUrls: List<String>,
        cardSize: String,
        fullSize: String
    ): List<MediaArtSource> {
        val out = mutableListOf<MediaArtSource>()
        val seenUrls = mutableSetOf<String>()
        val seenPaths = mutableSetOf<String>()

        tmdbPaths.forEach { raw ->
            val path = raw?.takeIf { it.isNotBlank() } ?: return@forEach
            if (!seenPaths.add(path)) return@forEach
            val card = tmdbImage(path, cardSize) ?: return@forEach
            val full = tmdbImage(path, fullSize)
            seenUrls += normalizeUrl(card)
            full?.let { seenUrls += normalizeUrl(it) }
            out += MediaArtSource(
                tmdbPath = path,
                remoteUrl = null,
                cardUrl = card,
                fullUrl = full
            )
        }

        remoteUrls.forEach { raw ->
            val url = raw.trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val normalized = normalizeUrl(url)
            if (!seenUrls.add(normalized)) return@forEach
            out += MediaArtSource(
                tmdbPath = null,
                remoteUrl = url,
                cardUrl = fanartBigPreviewUrl(url),
                fullUrl = url
            )
        }
        return out
    }

    /**
     * URL identity for the dedupe. Case and surrounding space are the only things
     * normalized: two URLs that differ by a query string or a size token are
     * different entries here, on purpose (a near-dupe is accepted, see the file
     * header).
     */
    private fun normalizeUrl(url: String): String = url.trim().lowercase()

    private fun cards(
        sources: List<MediaArtSource>,
        idPrefix: String,
        title: String,
        portrait: Boolean
    ): List<MediaCardItem> = sources.map { source ->
        MediaCardItem(
            id = "$idPrefix:${source.identity}",
            imageUrl = source.cardUrl,
            badge = null,
            title = title,
            fullImageUrl = source.fullUrl,
            portrait = portrait,
            imagePath = source.tmdbPath,
            remoteUrl = source.remoteUrl,
            artSource = if (source.remoteUrl != null) {
                ImageOverrides.SOURCE_FANART
            } else {
                ImageOverrides.SOURCE_TMDB
            }
        )
    }

    /** The rungs the rail's backdrop card and its fullscreen view draw at. */
    private const val BACKDROP_CARD_SIZE = "w780"
    private const val BACKDROP_FULL_SIZE = "w1280"

    /** The rungs the poster page's portrait card and its fullscreen view use. */
    private const val POSTER_CARD_SIZE = "w500"
    private const val POSTER_FULL_SIZE = "w780"
}
