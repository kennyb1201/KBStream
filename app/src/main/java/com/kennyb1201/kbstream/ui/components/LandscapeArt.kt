package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.fanart.FanartArtRepository
import com.kennyb1201.kbstream.data.fanart.FanartArtTelemetry
import com.kennyb1201.kbstream.data.fanart.FanartKind
import com.kennyb1201.kbstream.data.images.ImageOverrides
import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.data.tmdb.bestLogoPath
import com.kennyb1201.kbstream.data.tmdb.cardBackdropPath
import kotlinx.coroutines.async
import com.kennyb1201.kbstream.data.runCatchingCancellable
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The landscape-card artwork vocabulary, shared by the two screens that resolve
 * it: Home's rails and the KB folder layouts.
 *
 * Both draw [LandscapeCard]s, so both need the same three answers - what key an
 * item's artwork is filed under, which of TMDB's images to prefer, and what the
 * add-on's own fields are worth when TMDB has nothing. Each screen had its own
 * copy of all three, and they had already drifted: the folder resolver dropped
 * any media type it did not recognize while its layouts read every unrecognized
 * type as "movie", so those items were looked up under a key that could not
 * exist and were re-attempted on every rails change. One implementation, pinned
 * by `LandscapeArtTest`, is what keeps that from being a thing that can happen
 * twice.
 */

/**
 * The key one item's landscape-card artwork is filed under.
 *
 * Four places share this string and none of them is compiled against the
 * others' use of it: the rail builders write `Rail.landscapeArt` under it,
 * HomeScreen's landscape card reads it back, the view model files the art it has
 * already resolved under it (see `previousLandscapeArt` and the per-build memo
 * beside it), and the folder screens write and read their own map with it. A
 * spelling that drifted in any one of them would neither fail to compile nor
 * throw: the lookup would return null, every card would fall back to its add-on
 * backdrop, and every rebuild would resolve artwork it had already resolved.
 * That is a silent failure wearing a plausible symptom ("the landscape cards
 * look plain"), so the format is built here, in one place, and pinned by
 * `LandscapeArtTest`.
 *
 * The type in the key is the type the artwork was looked up BY
 * ([TmdbRepository.normalizeMediaType]), not the add-on's raw string, because
 * that is the only spelling two sources of the same title can be expected to
 * agree on: an add-on calling a show "tv" and another calling it "series" - or
 * "anime.series" - have to file one entry, or the second spelling pays for a
 * second lookup. It is also what makes a film's backdrop unreachable from a
 * show's card, since a TMDB and an add-on id can be the same string.
 *
 * [id] is whatever the add-on called the title and is deliberately not parsed
 * here - for TMDB-sourced rails it already carries its own namespace
 * ("tmdb:603"), so the result has more than one colon in it. The key is opaque:
 * only ever built and compared, never taken apart.
 */
internal fun landscapeArtKey(type: String, id: String): String =
    "${TmdbRepository.normalizeMediaType(type)}:$id"

/**
 * [landscapeArtKey] for a caller holding the item rather than its parts - the
 * card, and anything else that has a [MetaPreview] to hand.
 *
 * One spelling of the format, not two: this must stay a delegation.
 */
internal fun MetaPreview.landscapeArtKey(): String = landscapeArtKey(type, id)

/**
 * The `artType` a TMDB COLLECTION's card is resolved under.
 *
 * A collection is not a title, in two ways that both matter here: its id is a
 * different TMDB id space (collection 55 is not film 55, so a card must never
 * read a title's image choice for it - see the image-override lookup in
 * `GlobalPosterCard`), and its art cannot come from a detail response, so the
 * resolver has to be told which of the two it was handed. This spelling says so,
 * and it is what keeps a collection's entry key (`collection:55`) apart from a
 * film's.
 */
internal const val ART_TYPE_COLLECTION = "collection"

/**
 * Whether [type] names a TMDB collection rather than a title.
 *
 * Read through [TmdbRepository.normalizeMediaType] like every other type in this
 * vocabulary, so a caller spelling it "Collection" or with stray whitespace is
 * the same request rather than a silent second entry.
 */
internal fun isCollectionArtType(type: String?): Boolean =
    type != null && TmdbRepository.normalizeMediaType(type) == ART_TYPE_COLLECTION

/**
 * The number a landscape card shows at [index] of a rail, or null when the rail
 * is not a ranking and the card shows none.
 *
 * The rank of a title is its position in the rail, not a field of the item: the
 * add-on sends its ranking as the order of its catalog ("Top Movies Today"
 * arrives ranked, first to tenth), and every rail keeps the order it was given.
 * It is read off the items *on screen* rather than off what the add-on sent, so
 * a title the digital-release filter or the kids ceiling dropped leaves no gap:
 * the numbers stay contiguous and keep matching the row the viewer is reading.
 *
 * Only the pinned rows are rankings - see `Rail.ranked` for which ones and why
 * they cannot simply show the ranking their own artwork carries.
 */
internal fun landscapeRank(ranked: Boolean, index: Int): Int? =
    if (ranked) index + 1 else null

/** Whether an artwork URL is Fanart art with a baked-in title treatment. */
internal fun isFanartArtworkUrl(url: String?): Boolean =
    url != null && url.contains("fanart.tv/")

/**
 * Whether a URL is a Fanart BANNER (the ~5.4:1 strip), as opposed to a 16:9
 * thumb. Derived from the path segment so a user-chosen banner override gets
 * the same letterboxed render as an automatic last-resort banner.
 */
internal fun isFanartBannerUrl(url: String?): Boolean {
    if (!isFanartArtworkUrl(url)) return false
    val path = url!!.substringBefore('?').substringBefore('#').lowercase()
    return path.split('/').any { segment -> segment.contains("banner") }
}

/**
 * The automatic landscape chain (spec 2026-12-17, Batch A):
 * thumb -> TMDB backdrop -> banner -> add-on (which `landscapeArtEntry` adds).
 *
 * A thumb is 16:9 and purpose-built for the card; TMDB's alternate backdrop is
 * also card-shaped; the wide banner is the last resort before the add-on so it
 * still draws (letterboxed) rather than showing nothing.
 */
internal fun mergeFanartLandscapeArt(
    tmdbArt: Pair<String?, String?>,
    fanartThumb: String?,
    fanartBanner: String?,
    request: LandscapeArtRequest
): Pair<String?, String?> {
    if (isCollectionArtType(request.type) || request.tmdbOnly) return tmdbArt
    return when {
        !fanartThumb.isNullOrBlank() -> fanartThumb to null
        !tmdbArt.first.isNullOrBlank() -> tmdbArt
        !fanartBanner.isNullOrBlank() -> fanartBanner to null
        else -> tmdbArt
    }
}

/** The winning source name for the landscape telemetry line. */
internal fun landscapeArtWinningSource(
    tmdbArt: Pair<String?, String?>,
    fanartThumb: String?,
    fanartBanner: String?,
    request: LandscapeArtRequest
): String = when {
    request.tmdbOnly || isCollectionArtType(request.type) ->
        if (tmdbArt.first.isNullOrBlank()) "addon" else "tmdb"
    !fanartThumb.isNullOrBlank() -> "thumb"
    !tmdbArt.first.isNullOrBlank() -> "tmdb"
    !fanartBanner.isNullOrBlank() -> "banner"
    else -> "addon"
}

/**
 * One item to resolve artwork for.
 *
 * The two screens hold different item types (Home's [MetaPreview], the folder
 * screens' `KBContentItem`) with different field names for the same things, so
 * this is the shape they can both state: what to look up, and what the add-on
 * already offers for the backdrop (its clearlogo is deliberately NOT carried -
 * see [landscapeArtEntry]).
 */
internal data class LandscapeArtRequest(
    val id: String,
    val type: String,
    val addonBackdrop: String? = null,
    /**
     * Pinned "Top ... Today" rails: their add-on backgrounds carry burned-in
     * promo text, so they are never usable as card art - TMDB or nothing.
     */
    val tmdbOnly: Boolean = false
) {

    /** The entry key; see [landscapeArtKey]. */
    val key: String get() = landscapeArtKey(type, id)
}

/**
 * The two artwork URLs TMDB offers for this detail, or a pair of nulls when it
 * has none - the answer every caller's lookup has to produce.
 *
 * The backdrop is [cardBackdropPath], never the detail's primary backdrop: the
 * primary is what the hero is already showing, and cards that mirror it read as
 * a mistake rather than as artwork.
 */
internal fun TmdbDetail?.landscapeArtUrls(
    /**
     * The viewer's image choices, when the caller has already read them. The
     * default is the live mirror ([ImageOverrides.paths]), so a surface that
     * resolves art without having the mirror to hand still honors the choice.
     */
    overrides: Map<String, String> = ImageOverrides.paths.value
): Pair<String?, String?> {

    // The still the viewer chose for landscape cards wins over the alternate
    // TMDB image below (see ImageOverrides). It is TMDB's own artwork, chosen
    // deliberately, so it also overrides a pinned rail's "TMDB or nothing"
    // rule - which exists to keep an ADD-ON's promo background out, not to
    // refuse the viewer's own pick.
    //
    // Read through the whole chain rather than the one surface: a card whose
    // title has only the all-screens still chosen draws that, which is what
    // makes one choice reach every card in the app (see
    // ImageOverrides.backdropPathFor).
    val chosen = ImageOverrides.backdropPathFor(
        paths = overrides,
        tmdbId = this?.id,
        screen = ImageOverrides.SCREEN_LANDSCAPE_CARD
    )

    val backdrop =
        chosen?.let { value ->
            ImageOverrides.fanartUrlOf(value)?.let { com.kennyb1201.kbstream.data.fanart.fanartBigPreviewUrl(it) }
                ?: TmdbRepository.cardBackdropUrl(value)
        }
            ?: this?.cardBackdropPath()
                ?.takeIf { it.isNotBlank() }
                ?.let { TmdbRepository.cardBackdropUrl(it) }

    val logo =
        this?.bestLogoPath()
            ?.takeIf { it.isNotBlank() }
            ?.let { TmdbRepository.LOGO_CARD_BASE + it }

    return backdrop to logo
}

/**
 * The entry [request] is filed under, given [tmdbArt].
 *
 * Pure, and the only place the merge rules exist. Both branches write an entry
 * for EVERY request, including one TMDB had nothing for: "no entry" is how a
 * rail says "resolve me again" (see `previousLandscapeArt` and
 * `applyLandscapeArt`), so dropping an empty answer would make the same title
 * cost a lookup on every build.
 */
internal fun landscapeArtEntry(
    tmdbArt: Pair<String?, String?>,
    request: LandscapeArtRequest
): Pair<String?, String?> {

    if (request.tmdbOnly) {
        // TMDB or nothing, spelled as BLANK markers rather than as nulls:
        // LandscapeCard treats blank exactly like missing, so the card renders
        // its clean title-only treatment while the entry still counts as
        // resolved. Nothing on such a rail may ever fall back to the add-on
        // background, which is the whole point of the flag.
        return (tmdbArt.first ?: "") to (tmdbArt.second ?: "")
    }

    val addonBackdrop = request.addonBackdrop?.takeIf { it.isNotBlank() }

    // Backdrop: an ALTERNATE TMDB image wins over the add-on's own background,
    // which is usually the same primary image the hero is showing.
    //
    // Logo: TMDB's English wordmark is the ONLY source. The add-on's own
    // clearlogo used to be preferred here, on the theory that a provider ships
    // the right language for the title it carries - but a catalog's `logo` is a
    // bare URL with no language on it, and a localized catalog ships its own
    // locale's wordmark, so that rule is what put a FOREIGN clearlogo on the
    // cards even after the TMDB pick had been made English-only. There is
    // nothing in the URL to test the language against, so the untestable source
    // is simply not drawn: with no English TMDB mark the card shows its plain
    // title rather than a mark of unknown language.
    //
    // A COLLECTION's mark is the exception, because TMDB has none to prefer: the
    // resolver asks fanart for it (spec 2026-11-23) and hands it in here as the
    // pair's logo, so this rule carries it through untouched. Fanart's collection
    // clearlogos are the franchise wordmark itself, with no language variants.
    return (tmdbArt.first ?: addonBackdrop) to tmdbArt.second
}


/**
 * The landscape-card rung for the rail/folder resolvers.
 *
 * Chain order (spec 2026-12-17, Batch A): user override -> Fanart thumb ->
 * TMDB backdrop -> Fanart banner -> add-on. The caller has already resolved
 * [tmdbArt] (TMDB's automatic pair); the user's explicit override is applied
 * live by the card helper on top. A pinned `tmdbOnly` rail never consults
 * Fanart. A title with no TVDB/TMDB id skips the Fanart leg silently; a
 * failed/empty lookup leaves the TMDB answer as-is.
 */
internal suspend fun resolveFanartLandscapeArt(
    fanart: FanartArtRepository,
    detail: TmdbDetail?,
    request: LandscapeArtRequest,
    tmdbArt: Pair<String?, String?>
): Pair<String?, String?> {
    if (isCollectionArtType(request.type) || request.tmdbOnly) {
        return mergeFanartLandscapeArt(tmdbArt, null, null, request)
    }
    val tmdbId = ImageOverrides.tmdbIdOf(request.id) ?: detail?.id
    val candidates = if (detail == null) {
        null
    } else {
        runCatchingCancellable {
            val movie = TmdbRepository.normalizeMediaType(request.type) == "movie"
            val fanartId = if (movie) {
                tmdbId ?: detail.id
            } else {
                detail.externalIds?.tvdbId?.takeIf { it > 0 }
            }
            if (fanartId != null && fanartId > 0) {
                fanart.landscapeArtCandidates(
                    kind = if (movie) FanartKind.Movie else FanartKind.Tv,
                    id = fanartId
                )
            } else {
                null
            }
        }.getOrNull()
    }
    val thumbUrl = candidates?.thumb?.url
    val bannerUrl = candidates?.banner?.url
    FanartArtTelemetry.noteLandscape(
        landscapeArtWinningSource(tmdbArt, thumbUrl, bannerUrl, request)
    )
    return mergeFanartLandscapeArt(tmdbArt, thumbUrl, bannerUrl, request)
}

/**
 * Resolves artwork for every request, in parallel, keyed ready to merge into a
 * rail's or folder's map.
 *
 * [tmdbArtOf] is the caller's lookup, because what a screen caches, throttles
 * and traces is genuinely its own business: Home keeps a per-build memo of the
 * answers (see `landscapeLookupMemo`, which is what stops a title TMDB has
 * nothing for being asked about once per rail) plus its own semaphore, while the
 * folder screens have a semaphore and no memo. The key, the fallbacks and the
 * fan-out are the parts they have to agree on, and they are here.
 *
 * A caller with nothing worth asking - a media type TMDB cannot answer for -
 * returns a pair of nulls from [tmdbArtOf] rather than skipping the item, so the
 * miss is filed and not retried.
 */
internal suspend fun landscapeArtFor(
    requests: List<LandscapeArtRequest>,
    tmdbArtOf: suspend (LandscapeArtRequest) -> Pair<String?, String?>
): Map<String, Pair<String?, String?>> {

    if (requests.isEmpty()) return emptyMap()

    return coroutineScope {
        requests.map { request ->
            async {
                request.key to landscapeArtEntry(
                    tmdbArt = tmdbArtOf(request),
                    request = request
                )
            }
        }.awaitAll().toMap()
    }
}
