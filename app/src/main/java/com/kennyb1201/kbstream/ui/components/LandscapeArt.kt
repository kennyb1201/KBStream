package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.fanart.FanartArtRepository
import com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry
import com.kennyb1201.kbstream.data.fanart.FanartKind
import com.kennyb1201.kbstream.data.fanart.fanartBigPreviewUrl
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.bestCardBackdropChoice
import com.kennyb1201.kbstream.data.tmdb.bestCardBackdropPathLegacy
import com.kennyb1201.kbstream.data.tmdb.TmdbLogoPickSource
import com.kennyb1201.kbstream.data.tmdb.pickBestTmdbLogo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The landscape-card artwork vocabulary, shared by the screens that resolve it.
 *
 * House style (2026-12-30): a CLEAN backdrop carries a corner clearlogo; art
 * that already carries its own title (Fanart thumb/banner, a non-clean TMDB
 * fallback, an add-on/poster fallback, or a Fanart user override) is BAKED and
 * suppresses the corner completely. The verdict and its provenance travel with
 * the URLs as one atomic value, so cards never re-derive "baked" from a URL
 * substring.
 */

internal fun landscapeArtKey(type: String, id: String): String =
    "${TmdbRepository.normalizeMediaType(type)}:$id"

internal fun MetaPreview.landscapeArtKey(): String = landscapeArtKey(type, id)

internal const val ART_TYPE_COLLECTION = "collection"

internal fun isCollectionArtType(type: String?): Boolean =
    type != null && TmdbRepository.normalizeMediaType(type) == ART_TYPE_COLLECTION

internal fun landscapeRank(ranked: Boolean, index: Int): Int? =
    if (ranked) index + 1 else null

/** Whether an artwork URL is Fanart art with a baked-in title treatment. */
internal fun isFanartArtworkUrl(url: String?): Boolean =
    url != null && url.contains("fanart.tv/")

/**
 * Whether a URL is a Fanart BANNER (the ~5.4:1 strip), as opposed to a 16:9
 * thumb/background. Only used to choose letterboxed rendering; baked/corner
 * suppression is decided by [LandscapeArt.baked], never by URL inspection.
 */
internal fun isFanartBannerUrl(url: String?): Boolean {
    if (!isFanartArtworkUrl(url)) return false
    val path = url!!.substringBefore('?').substringBefore('#').lowercase()
    return path.split('/').any { segment -> segment.contains("banner") }
}

/** Where the corner clearlogo came from, for diagnostics. */
enum class LandscapeLogoSource {
    EN,
    NEUTRAL,
    FANART;

    companion object {
        fun fromWire(value: String?): LandscapeLogoSource? =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
    }
}

/** Where a landscape card's artwork came from. */
enum class LandscapeArtSource {
    NONE,
    TMDB_CLEAN,
    TMDB_EN_RESCUE,
    TMDB_BAKED,
    FANART_CLEAN,
    FANART_THUMB,
    FANART_BANNER,
    ADDON,
    POSTER,
    OVERRIDE_TMDB,
    OVERRIDE_FANART
}

/**
 * One atomic landscape-card answer: the backdrop, the corner logo and the
 * baked verdict with provenance. `first`/`second` are compatibility accessors
 * for the old Pair-shaped consumers.
 */
data class LandscapeArt(
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val baked: Boolean = false,
    val source: LandscapeArtSource = LandscapeArtSource.NONE,
    val suppressedBy: String? = if (baked) "baked" else null,
    val logoSource: LandscapeLogoSource? = null
) {
    /** Best clean-corner logo fact kept even when this verdict suppresses it. */
    internal var cornerLogoUrl: String? = logoUrl

    /** Language/source of the known corner logo, even when suppressed. */
    internal var cornerLogoSource: LandscapeLogoSource? = logoSource

    val first: String? get() = backdropUrl
    val second: String? get() = logoUrl

    fun toPair(): Pair<String?, String?> = backdropUrl to logoUrl
}

/**
 * The resolver's raw candidate facts, independent of the per-request add-on
 * fallback and Top 10 rule, so one cached lookup can be merged safely for every
 * surface and language.
 */
internal data class LandscapeArtSources(
    val tmdbClean: String? = null,
    val tmdbFallback: String? = null,
    val tmdbLogo: String? = null,
    val fanartBackground: String? = null,
    val fanartLogo: String? = null,
    val fanartThumb: String? = null,
    val fanartBanner: String? = null,
    val tmdbLogoSource: LandscapeLogoSource? = null
) {
    val isEmpty: Boolean
        get() = tmdbClean.isNullOrBlank() && tmdbFallback.isNullOrBlank() &&
            tmdbLogo.isNullOrBlank() && fanartBackground.isNullOrBlank() &&
            fanartLogo.isNullOrBlank() && fanartThumb.isNullOrBlank() &&
            fanartBanner.isNullOrBlank()
}

/** The source-result plus whether every consulted service answered. */
internal data class LandscapeSourcesAnswer(
    val sources: LandscapeArtSources,
    val answered: Boolean
)

/**
 * One item to resolve artwork for. The add-on's own clearlogo is never carried:
 * only TMDB's English/neutral wordmark or Fanart's English/neutral logo may be drawn.
 */
internal data class LandscapeArtRequest(
    val id: String,
    val type: String,
    val addonBackdrop: String? = null,
    /**
     * Pinned "Top ... Today" rails: their add-on backgrounds carry burned-in
     * promo text, so they are never usable as card art - TMDB or nothing. The
     * built-in Top 10 rails also keep their legacy art/logo treatment.
     */
    val tmdbOnly: Boolean = false
) {
    val key: String get() = landscapeArtKey(type, id)
}

/**
 * The one house-style decision over raw candidate facts.
 *
 * Ranking:
 * 1. Clean TMDB backdrop (provably textless) + corner logo; else clean Fanart
 *    background + corner logo (TMDB first, Fanart second).
 * 2. Baked-only (suppress corner): no rescue path can put a corner logo over
 *    already-baked art. Fanart thumb ranks above TMDB's baked fallback and the
 *    wide Fanart banner stays the last resort, matching the candidate chain:
 *    Fanart thumb, TMDB fallback, Fanart banner, add-on fallback.
 *
 * `tmdbOnly` preserves the fenced Top 10 rails' legacy pair/logo treatment.
 */
internal fun decideLandscapeArt(
    sources: LandscapeArtSources,
    request: LandscapeArtRequest
): LandscapeArt {
    val art = landscapeArtVerdict(sources, request)
    LandscapeArtTelemetry.note(art)
    return art
}

private fun landscapeArtVerdict(
    sources: LandscapeArtSources,
    request: LandscapeArtRequest
): LandscapeArt {
    val cornerLogo = sources.tmdbLogo?.takeIf { it.isNotBlank() }
        ?: sources.fanartLogo?.takeIf { it.isNotBlank() }
    val cornerSource = when {
        !sources.tmdbLogo.isNullOrBlank() ->
            sources.tmdbLogoSource ?: LandscapeLogoSource.EN
        !sources.fanartLogo.isNullOrBlank() -> LandscapeLogoSource.FANART
        else -> null
    }
    if (request.tmdbOnly) {
        val backdrop = sources.tmdbClean ?: sources.tmdbFallback ?: ""
        val logo = sources.tmdbLogo ?: ""
        val logoSrc = if (logo.isNotBlank()) {
            sources.tmdbLogoSource ?: LandscapeLogoSource.EN
        } else {
            null
        }
        return LandscapeArt(
            backdropUrl = backdrop,
            logoUrl = logo,
            baked = false,
            source = LandscapeArtSource.TMDB_CLEAN,
            suppressedBy = null,
            logoSource = logoSrc
        ).also {
            it.cornerLogoUrl = logo
            it.cornerLogoSource = logoSrc
        }
    }

    val tmdbClean = sources.tmdbClean?.takeIf { it.isNotBlank() }
    val fanartClean = sources.fanartBackground?.takeIf { it.isNotBlank() }
    val clean = tmdbClean ?: fanartClean
    if (clean != null) {
        return LandscapeArt(
            backdropUrl = clean,
            logoUrl = cornerLogo,
            baked = false,
            source = if (tmdbClean != null) {
                LandscapeArtSource.TMDB_CLEAN
            } else {
                LandscapeArtSource.FANART_CLEAN
            },
            suppressedBy = null,
            logoSource = cornerSource
        ).also {
            it.cornerLogoUrl = cornerLogo
            it.cornerLogoSource = cornerSource
        }
    }

    val tmdbFallback = sources.tmdbFallback?.takeIf { it.isNotBlank() }
    val thumb = sources.fanartThumb?.takeIf { it.isNotBlank() }
    // Fanart order: the 16:9 thumb sits above TMDB's baked fallback; the wide
    // banner stays the last resort before the add-on fallback.
    if (thumb != null) {
        return LandscapeArt(
            backdropUrl = thumb,
            logoUrl = null,
            baked = true,
            source = LandscapeArtSource.FANART_THUMB,
            suppressedBy = "thumb"
        ).also {
            it.cornerLogoUrl = cornerLogo
            it.cornerLogoSource = cornerSource
        }
    }
    if (tmdbFallback != null) {
        return LandscapeArt(
            backdropUrl = tmdbFallback,
            logoUrl = null,
            baked = true,
            source = LandscapeArtSource.TMDB_BAKED,
            suppressedBy = "tmdb-baked"
        ).also {
            it.cornerLogoUrl = cornerLogo
            it.cornerLogoSource = cornerSource
        }
    }
    val banner = sources.fanartBanner?.takeIf { it.isNotBlank() }
    if (banner != null) {
        return LandscapeArt(
            backdropUrl = banner,
            logoUrl = null,
            baked = true,
            source = LandscapeArtSource.FANART_BANNER,
            suppressedBy = "banner"
        ).also {
            it.cornerLogoUrl = cornerLogo
            it.cornerLogoSource = cornerSource
        }
    }
    val addon = request.addonBackdrop?.takeIf { it.isNotBlank() }
    if (addon != null) {
        return LandscapeArt(
            backdropUrl = addon,
            logoUrl = null,
            baked = true,
            source = LandscapeArtSource.ADDON,
            suppressedBy = "addon"
        ).also {
            it.cornerLogoUrl = cornerLogo
            it.cornerLogoSource = cornerSource
        }
    }
    return LandscapeArt(logoSource = cornerSource).also {
        it.cornerLogoUrl = cornerLogo
        it.cornerLogoSource = cornerSource
    }
}

/**
 * Compatibility merge for the old Pair-shaped callers/tests: treats the first
 * half as clean TMDB art and the second as its logo, then applies the one
 * house-style decision.
 */
internal fun mergeFanartLandscapeArt(
    tmdbArt: Pair<String?, String?>,
    fanartThumb: String?,
    fanartBanner: String?,
    request: LandscapeArtRequest,
    fanartBackground: String? = null,
    fanartLogo: String? = null
): Pair<String?, String?> {
    val sources = LandscapeArtSources(
        tmdbClean = tmdbArt.first,
        tmdbLogo = tmdbArt.second,
        fanartBackground = fanartBackground,
        fanartLogo = fanartLogo,
        fanartThumb = fanartThumb,
        fanartBanner = fanartBanner
    )
    return decideLandscapeArt(sources, request).toPair()
}

/** The winning source name for the landscape telemetry line. */
internal fun landscapeArtWinningSource(
    tmdbArt: Pair<String?, String?>,
    fanartThumb: String?,
    fanartBanner: String?,
    request: LandscapeArtRequest,
    fanartBackground: String? = null,
    fanartLogo: String? = null
): String {
    val sources = LandscapeArtSources(
        tmdbClean = tmdbArt.first,
        tmdbLogo = tmdbArt.second,
        fanartBackground = fanartBackground,
        fanartLogo = fanartLogo,
        fanartThumb = fanartThumb,
        fanartBanner = fanartBanner
    )
    return when (decideLandscapeArt(sources, request).source) {
        LandscapeArtSource.TMDB_CLEAN,
        LandscapeArtSource.TMDB_EN_RESCUE,
        LandscapeArtSource.TMDB_BAKED -> "tmdb"
        LandscapeArtSource.FANART_CLEAN -> "background"
        LandscapeArtSource.FANART_THUMB -> "thumb"
        LandscapeArtSource.FANART_BANNER -> "banner"
        LandscapeArtSource.OVERRIDE_TMDB -> "override"
        LandscapeArtSource.OVERRIDE_FANART -> "override"
        else -> "addon"
    }
}

/**
 * The TMDB candidate facts for a title: clean backdrop (or the override the
 * viewer chose), fallback English/primary backdrop, and TMDB's allowed logo
 * (English first, then neutral).
 */
internal fun TmdbDetail?.landscapeArtSources(
    overrides: Map<String, String> = ImageOverrides.paths.value,
    legacyRanking: Boolean = false
): LandscapeArtSources {
    if (this == null) return LandscapeArtSources()
    val logoPick = pickBestTmdbLogo(
        images?.logos.orEmpty(),
        appLanguage = TmdbLanguage.explicitAppLanguage()
    )
    val logo = logoPick
        ?.path
        ?.takeIf { it.isNotBlank() }
        ?.let { TmdbRepository.LOGO_CARD_BASE + it }
    val logoSource = if (logo != null) {
        when (logoPick?.source) {
            TmdbLogoPickSource.EN -> LandscapeLogoSource.EN
            TmdbLogoPickSource.NEUTRAL -> LandscapeLogoSource.NEUTRAL
            null -> null
        }
    } else {
        null
    }

    val chosen = ImageOverrides.backdropPathFor(
        paths = overrides,
        tmdbId = id,
        screen = ImageOverrides.SCREEN_LANDSCAPE_CARD
    )
    if (chosen != null) {
        val fanart = ImageOverrides.fanartUrlOf(chosen)
        if (fanart != null) {
            return LandscapeArtSources(
                fanartThumb = fanartBigPreviewUrl(fanart),
                tmdbLogo = logo,
                tmdbLogoSource = logoSource
            )
        }
        return LandscapeArtSources(
            tmdbClean = TmdbRepository.cardBackdropUrl(chosen),
            tmdbLogo = logo,
            tmdbLogoSource = logoSource
        )
    }

    if (legacyRanking) {
        // Fence: the built-in Top 10 rails keep the exact legacy TMDB ranking.
        val path = bestCardBackdropPathLegacy(
            backdrops = images?.backdrops.orEmpty(),
            primaryPath = backdropPath
        )
        return LandscapeArtSources(
            tmdbFallback = path?.let { TmdbRepository.cardBackdropUrl(it) },
            tmdbLogo = logo,
            tmdbLogoSource = logoSource
        )
    }

    val choice = bestCardBackdropChoice(
        backdrops = images?.backdrops.orEmpty(),
        primaryPath = backdropPath
    )
    val cleanUrl = choice.path
        ?.takeIf { choice.clean }
        ?.let { TmdbRepository.cardBackdropUrl(it) }
    val fallbackUrl = choice.path
        ?.takeIf { !choice.clean }
        ?.let { TmdbRepository.cardBackdropUrl(it) }
    return LandscapeArtSources(
        tmdbClean = cleanUrl,
        tmdbFallback = fallbackUrl,
        tmdbLogo = logo,
        tmdbLogoSource = logoSource
    )
}

/**
 * Compatibility pair view over [landscapeArtSources]: the old alternate
 * backdrop and TMDB's logo.
 */
internal fun TmdbDetail?.landscapeArtUrls(
    overrides: Map<String, String> = ImageOverrides.paths.value
): Pair<String?, String?> {
    val sources = landscapeArtSources(overrides)
    return (sources.tmdbClean ?: sources.tmdbFallback ?: sources.fanartThumb) to sources.tmdbLogo
}

/**
 * Compatibility pair wrapper over the one house-style decision. Kept for the
 * older pure tests; new callers use [decideLandscapeArt] / [landscapeArtFor].
 */
internal fun landscapeArtEntry(
    tmdbArt: Pair<String?, String?>,
    request: LandscapeArtRequest
): Pair<String?, String?> {
    if (request.tmdbOnly) {
        return (tmdbArt.first ?: "") to (tmdbArt.second ?: "")
    }
    val sources = LandscapeArtSources(
        tmdbClean = tmdbArt.first,
        tmdbLogo = tmdbArt.second
    )
    return decideLandscapeArt(sources, request).toPair()
}

/**
 * Fanart lookup for one request, merged onto the TMDB sources. The returned
 * `answered` is false when any consulted leg failed, so callers never write a
 * partial failure pair into a month-long cache row.
 */
internal suspend fun resolveFanartLandscapeSources(
    fanart: FanartArtRepository,
    detail: TmdbDetail?,
    request: LandscapeArtRequest,
    tmdbSources: LandscapeArtSources,
    tmdbRepository: TmdbRepository? = null
): LandscapeSourcesAnswer {
    if (isCollectionArtType(request.type) || request.tmdbOnly) {
        return LandscapeSourcesAnswer(tmdbSources, answered = true)
    }
    val tmdbId = ImageOverrides.tmdbIdOf(request.id) ?: detail?.id
    if (detail == null) {
        // A1: a missing detail is not a proven no-art answer.
        return LandscapeSourcesAnswer(tmdbSources, answered = false)
    }
    val movie = TmdbRepository.normalizeMediaType(request.type) == "movie"
    var fanartId = if (movie) {
        tmdbId ?: detail.id
    } else {
        detail.externalIds?.tvdbId?.takeIf { it > 0 }
    }
    var fanartProvenInapplicable = false
    if ((fanartId == null || fanartId <= 0) && !movie) {
        // A3: a slim `tt` detail has no external_ids; consult the repository's
        // external-id resolver before deciding Fanart is inapplicable.
        if (tmdbRepository != null) {
            val resolvedTvdb = runCatchingCancellable {
                tmdbRepository.resolveTvdbId(detail.id, request.type)
            }.getOrNull()
            if (resolvedTvdb != null && resolvedTvdb > 0) {
                fanartId = resolvedTvdb
            } else if (tmdbRepository.hasProvenNoTvdbMapping(detail.id, request.type)) {
                fanartProvenInapplicable = true
            } else {
                return LandscapeSourcesAnswer(tmdbSources, answered = false)
            }
        } else if (detail.externalIds != null) {
            // A full payload with externalIds and no tvdb id is TMDB's own
            // no-mapping answer; a slim payload without externalIds is not.
            fanartProvenInapplicable = true
        } else {
            return LandscapeSourcesAnswer(tmdbSources, answered = false)
        }
    }
    if (fanartId == null || fanartId <= 0) {
        return LandscapeSourcesAnswer(tmdbSources, answered = fanartProvenInapplicable)
    }

    val answer = runCatchingCancellable {
        fanart.landscapeArtCandidatesAnswer(
            kind = if (movie) FanartKind.Movie else FanartKind.Tv,
            id = fanartId
        )
    }.getOrNull() ?: return LandscapeSourcesAnswer(tmdbSources, answered = false)

    val merged = tmdbSources.copy(
        fanartBackground = answer.background?.url,
        fanartLogo = answer.logo,
        fanartThumb = answer.thumb?.url,
        fanartBanner = answer.banner?.url
    )
    FanartArtTelemetry.noteLandscape(
        when {
            !merged.tmdbClean.isNullOrBlank() || !merged.fanartBackground.isNullOrBlank() -> {
                if (!merged.tmdbClean.isNullOrBlank()) "tmdb" else "background"
            }
            !merged.tmdbFallback.isNullOrBlank() -> "tmdb"
            !merged.fanartThumb.isNullOrBlank() -> "thumb"
            !merged.fanartBanner.isNullOrBlank() -> "banner"
            else -> "addon"
        }
    )
    return LandscapeSourcesAnswer(merged, answered = answer.answered)
}

/** Compatibility pair wrapper for the folder resolver. */
internal suspend fun resolveFanartLandscapeArt(
    fanart: FanartArtRepository,
    detail: TmdbDetail?,
    request: LandscapeArtRequest,
    tmdbArt: Pair<String?, String?>
): Pair<String?, String?> {
    val sources = LandscapeArtSources(tmdbClean = tmdbArt.first, tmdbLogo = tmdbArt.second)
    val resolved = resolveFanartLandscapeSources(fanart, detail, request, sources)
    return decideLandscapeArt(resolved.sources, request).toPair()
}

/**
 * Resolves the verdict for every request, in parallel, keyed ready to merge
 * into a rail's or folder's map. `tmdbArtOf` returns the raw candidate facts
 * (TMDB + Fanart) so the per-request house-style decision is applied once.
 */
internal suspend fun landscapeArtFor(
    requests: List<LandscapeArtRequest>,
    tmdbArtOf: suspend (LandscapeArtRequest) -> LandscapeArtSources
): Map<String, LandscapeArt> {
    if (requests.isEmpty()) return emptyMap()
    return coroutineScope {
        requests.map { request ->
            async {
                val sources = tmdbArtOf(request)
                request.key to decideLandscapeArt(sources, request)
            }
        }.awaitAll().toMap()
    }
}

/**
 * Counts-only diagnostics for the landscape-card clearlogo remainder (Batch D).
 * Never stores URLs, titles or keys.
 */
internal object LandscapeArtTelemetry {
    private val verdicts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val suppressed = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val logoSources = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val verdictOrder = listOf(
        "clean+logo",
        "clean+title",
        "en-rescue",
        "baked-known",
        "baked-no-logo",
        "unresolved"
    )
    private val suppressedOrder = listOf(
        "tmdb-baked",
        "thumb",
        "banner",
        "addon",
        "poster",
        "override-fanart"
    )

    fun note(art: LandscapeArt) {
        val knownCorner = art.logoUrl?.takeIf { it.isNotBlank() }
            ?: art.cornerLogoUrl?.takeIf { it.isNotBlank() }
        val logoSource = art.logoSource ?: art.cornerLogoSource
        if (knownCorner != null && logoSource != null) {
            logoSources.merge(logoSource.name.lowercase(), 1, Int::plus)
        }
        val verdict = when {
            art.source == LandscapeArtSource.NONE -> "unresolved"
            art.source == LandscapeArtSource.TMDB_EN_RESCUE -> "en-rescue"
            !art.baked && knownCorner != null -> "clean+logo"
            !art.baked -> "clean+title"
            knownCorner != null -> "baked-known"
            else -> "baked-no-logo"
        }
        verdicts.merge(verdict, 1, Int::plus)
        if (verdict == "baked-known") {
            suppressed.merge(art.suppressedBy ?: "baked", 1, Int::plus)
        }
    }

    fun line(): String {
        val verdictText = verdictOrder.joinToString(" ") { key ->
            "$key=${verdicts[key] ?: 0}"
        }
        val extraSuppressed = suppressed.keys
            .filter { it !in suppressedOrder }
            .sorted()
        val suppressedText = (suppressedOrder + extraSuppressed).joinToString(" ") { key ->
            "$key=${suppressed[key] ?: 0}"
        }
        val logoText = listOf("en", "neutral", "fanart").joinToString(" ") { key ->
            "$key=${logoSources[key] ?: 0}"
        }
        // Neutral logos are only accepted under Auto or a non-English app
        // language; explicit English stays English-only.
        val total = verdicts.values.sum()
        val logoTotal = logoSources.values.sum()
        return "landscape art $verdictText total=$total" +
            " suppressed[$suppressedText]" +
            " logo-src[$logoText]" +
            " logoTotal=$logoTotal"
    }

    fun resetForTest() {
        verdicts.clear()
        suppressed.clear()
        logoSources.clear()
    }
}
