package com.kennyb1201.kbstream.data.fanart

import java.util.Locale

/**
 * fanart.tv's rules: the URLs, the pick order, the season match and the cache
 * TTLs - with no network, no JSON and no Android, so all of it is pinnable from
 * a JVM test.
 *
 * fanart.tv fills the gaps TMDB leaves (a clearlogo for a title TMDB has none
 * for, season posters at all, a backdrop where TMDB has none). It is NEVER a
 * first choice: every caller reaches it only after TMDB answered nothing, so the
 * pick order here only ever ranks fanart's own entries.
 *
 * One call per title returns every image type in one body, so there is no
 * per-type request and no per-type cache.
 */

/** API v3.2, the current surface. */
internal const val FANART_API_BASE = "https://webservice.fanart.tv/v3"

/** The disk-key prefix; bumping it drops every standing entry at once. */
internal const val FANART_CACHE_DISK_PREFIX = "fanart_art_v1:"

/**
 * How long a bundle that FOUND artwork is trusted: 12h in memory, 30 days on disk
 * - the same pair the hero and entity-logo caches use, for the same reason (a
 * title's artwork changes about as often as TMDB gains an entry).
 */
internal const val FANART_MEMORY_TTL_MS = 12L * 60L * 60L * 1000L
internal const val FANART_DISK_TTL_MS = 30L * 24L * 60L * 60L * 1000L

/** A proven "fanart holds nothing for this title" is remembered for a day. */
internal const val FANART_MISS_TTL_MS = 24L * 60L * 60L * 1000L

/** A FAILED call is remembered for an hour - never mistaken for an answer. */
internal const val FANART_FAILURE_TTL_MS = 60L * 60L * 1000L

/** Session memo bound, matching the entity-logo cache's. */
internal const val FANART_MEMORY_MAX_ENTRIES = 128

/**
 * The id spaces fanart's v3 endpoint accepts, one each.
 *
 * Public because the repository is: a public class cannot expose an internal
 * type in a method signature, and [FanartArtRepository] is a graph provider now
 * (spec 2026-11-22, item 3).
 */
enum class FanartKind {
    /** `/v3/movies/{tmdbId}` */
    Movie,

    /** `/v3/tv/{tvdbId}` */
    Tv,

    /**
     * `/v3/movies/{tmdbCollectionId}?source=tmdb_collection` - a TMDB
     * COLLECTION's clearlogos (spec 2026-11-23, collection tiles).
     *
     * Its own kind, not `Movie` with a collection id, for two reasons: the
     * cache key has to keep the two id spaces apart (collection 55 and film 55
     * are different things), and the request has to carry
     * `source=tmdb_collection`. fanart's movies endpoint tries the TMDB MOVIE id
     * first and only reads the number as a collection when told to, so a bare
     * collection id would answer for whatever film shares it.
     */
    Collection
}

/** One image entry: `{ id, url, lang, likes, season? }`. */
data class FanartImage(
    val url: String,
    val lang: String? = null,
    val likes: Int = 0,
    /** `seasonposter` only: the season this poster is for, or null. */
    val season: String? = null,
    /** True when this entry came from an HD-prefixed fanart list. */
    val hd: Boolean = false
)

/**
 * One title's whole artwork bundle - what a single `/v3` call returns, grouped by
 * what a consumer can use.
 */
data class FanartArt(
    val logos: List<FanartImage> = emptyList(),
    val backgrounds: List<FanartImage> = emptyList(),
    val backgrounds4k: List<FanartImage> = emptyList(),
    val seasonPosters: List<FanartImage> = emptyList(),
    /**
     * `movieposter` / `tvposter` - the title's own 2:3 artwork (spec
     * 2026-11-15, fanart in the Media rail F2).
     *
     * The bundle parsed no general poster list until then: the only posters it
     * read were `seasonposter` entries, which say nothing about the title. This
     * is what the Detail Media row's Posters page merges after TMDB's own, and
     * it is DISTINCT from [seasonPosters] - one is the show, the other is one of
     * its seasons.
     */
    val posters: List<FanartImage> = emptyList(),
    val banners: List<FanartImage> = emptyList(),
    val thumbs: List<FanartImage> = emptyList(),
    val clearart: List<FanartImage> = emptyList(),
    val characterArt: List<FanartImage> = emptyList(),
    val discArt: List<FanartImage> = emptyList(),
    val movieArt: List<FanartImage> = emptyList(),
    val seasonBanners: List<FanartImage> = emptyList(),
    val seasonThumbs: List<FanartImage> = emptyList()
) {
    val isEmpty: Boolean
        get() = logos.isEmpty() &&
            backgrounds.isEmpty() &&
            backgrounds4k.isEmpty() &&
            seasonPosters.isEmpty() &&
            posters.isEmpty() &&
            banners.isEmpty() &&
            thumbs.isEmpty() &&
            clearart.isEmpty() &&
            characterArt.isEmpty() &&
            discArt.isEmpty() &&
            movieArt.isEmpty() &&
            seasonBanners.isEmpty() &&
            seasonThumbs.isEmpty()
}

/** The memory/disk key for one title's bundle. One spelling, one prefix. */
internal fun fanartCacheKey(kind: FanartKind, id: Int): String {
    val space = when (kind) {
        FanartKind.Movie -> "movie"
        FanartKind.Tv -> "tv"
        FanartKind.Collection -> "collection"
    }
    return "$FANART_CACHE_DISK_PREFIX$space:$id"
}

/**
 * The movies endpoint: by TMDB id, which every movie in this app already has.
 *
 * `client_key` is the USER's own fanart.tv key from Settings, and it is sent only
 * when they entered one: it is what buys the 2-day delay instead of the 7-day
 * project-key delay. It is a query parameter because that is the API's own shape;
 * it never goes in the build, in a log line, or anywhere but this URL.
 */
internal fun fanartMoviesUrl(tmdbId: Int, apiKey: String, clientKey: String?): String =
    fanartUrl(path = "movies", id = tmdbId.toString(), apiKey = apiKey, clientKey = clientKey)

/**
 * A COLLECTION's art, at the movies endpoint with `source=tmdb_collection`.
 *
 * The parameter is the whole identity guard: TMDB collection ids and TMDB movie
 * ids are both plain numbers, fanart's endpoint tries the movie id first, and
 * the docs say outright that a collection id must be declared as one
 * ("a TMDB collection ID is a number like a TMDB movie ID, so pass
 * source=tmdb_collection to look one up"). Without it, The Simpsons collection
 * (id 35) would answer for the film with id 35.
 *
 * fanart does answer collection ids here - its movie entries include the sets
 * the Kodi scraper reads them from - with `hdmovielogo`/`movielogo` and a `name`.
 */
internal fun fanartCollectionUrl(
    collectionId: Int,
    apiKey: String,
    clientKey: String?
): String = fanartUrl(
    path = "movies",
    id = collectionId.toString(),
    apiKey = apiKey,
    clientKey = clientKey,
    source = "tmdb_collection"
)

/**
 * The TV endpoint: by TVDB id, which the detail load already resolves alongside
 * the IMDb id (`TmdbRepository`'s `/external_ids`), so this needs no new id work.
 */
internal fun fanartTvUrl(tvdbId: Int, apiKey: String, clientKey: String?): String =
    fanartUrl(path = "tv", id = tvdbId.toString(), apiKey = apiKey, clientKey = clientKey)

internal fun fanartUrl(
    path: String,
    id: String,
    apiKey: String,
    clientKey: String?,
    source: String? = null
): String {
    val query = buildString {
        append("api_key=").append(fanartEncode(apiKey))
        clientKey?.takeIf { it.isNotBlank() }?.let { personal ->
            append("&client_key=").append(fanartEncode(personal))
        }
        // Last, so a URL with no source reads exactly as it always has.
        source?.let { append("&source=").append(fanartEncode(it)) }
    }
    return "$FANART_API_BASE/$path/$id?$query"
}

/**
 * The order every pick uses: English first, then a language-neutral entry, then
 * most liked, then the order the API sent.
 *
 * The same shape TMDB's own logo pick has, and for the same reason: fanart holds
 * artwork in many languages, and a foreign wordmark on an English card is the
 * hazard the TMDB filter was added to fix. A title with no English and no neutral
 * art still gets a logo (some is better than none) - it is only ranked last.
 * Season posters are the exception: they use [fanartSeasonPoster], which drops
 * foreign art instead of ranking it last.
 */
internal fun pickFanartImage(images: List<FanartImage>): FanartImage? =
    images
        .sortedWith(
            compareBy(
                { languageRank(it.lang) },
                { -it.likes }
            )
        )
        .firstOrNull()

/** The landscape-card fanart slots, each with its own language rule. */
internal enum class FanartLandscapeSlot { Logo, Background, Thumb, Banner }

/**
 * The house-style landscape picker (2026-12-30):
 * - logos are English-first, then language-neutral, and foreign art is dropped;
 * - clean backgrounds and the baked thumb/banner art are textless-first, then
 *   English, and foreign art is dropped.
 *
 * The older [pickFanartImage] keeps its some-is-better-than-none policy for the
 * non-landscape surfaces; landscape cards never draw an untestable foreign mark.
 */
internal fun pickFanartLandscapeImage(
    images: List<FanartImage>,
    slot: FanartLandscapeSlot,
    appLanguage: String? = null
): FanartImage? {
    fun neutral(lang: String?): Boolean {
        val clean = lang?.trim().orEmpty()
        return clean.isEmpty() || clean == "00"
    }
    fun provenTextless(lang: String?): Boolean = lang?.trim() == "00"
    fun english(lang: String?): Boolean = lang?.trim().equals("en", ignoreCase = true)
    // Explicit English must not borrow a language-neutral mark; Auto keeps the
    // legacy English-then-neutral fallback.
    val neutralLogoAllowed = appLanguage
        ?.trim()
        ?.lowercase(Locale.ROOT)
        ?.substringBefore('-') != "en"
    return images
        .mapNotNull { image ->
            val rank = when (slot) {
                FanartLandscapeSlot.Logo -> when {
                    english(image.lang) -> 0
                    neutral(image.lang) && neutralLogoAllowed -> 1
                    else -> null
                }
                FanartLandscapeSlot.Background -> when {
                    // Background uses the clean + corner treatment: only a
                    // PROVEN textless background (Fanart's explicit "00") is
                    // allowed. An absent language is unset, not proof of
                    // textless, so it is rejected rather than drawn baked.
                    provenTextless(image.lang) -> 0
                    else -> null
                }
                FanartLandscapeSlot.Thumb,
                FanartLandscapeSlot.Banner -> when {
                    neutral(image.lang) -> 0
                    english(image.lang) -> 1
                    else -> null
                }
            }
            rank?.let { image to it }
        }
        .sortedWith(
            compareBy<Pair<FanartImage, Int>> { it.second }
                .thenByDescending { it.first.likes }
        )
        .firstOrNull()
        ?.first
}

/** Whether a parsed Fanart bundle carries any allowed landscape logo candidate. */
internal fun fanartHasLogoCandidate(
    art: FanartArt,
    appLanguage: String? = null
): Boolean =
    pickFanartLandscapeImage(art.logos, FanartLandscapeSlot.Logo, appLanguage)
        ?.url
        ?.isNotBlank() == true

/**
 * Disk freshness for a found bundle: a bundle without an allowed logo candidate
 * is re-asked after 24 hours rather than pinning a logo-less answer for 30 days.
 */
internal fun fanartDiskTtlMs(
    art: FanartArt,
    appLanguage: String? = null
): Long =
    if (fanartHasLogoCandidate(art, appLanguage)) FANART_DISK_TTL_MS else FANART_MISS_TTL_MS

/**
 * The same English-first pick, with HD entries ahead of legacy ones for a type
 * whose lists mix both. Only used where HD is a meaningful quality rung.
 */
internal fun pickFanartHdImage(images: List<FanartImage>): FanartImage? =
    images
        .sortedWith(
            compareBy(
                { languageRank(it.lang) },
                { if (it.hd) 0 else 1 },
                { -it.likes }
            )
        )
        .firstOrNull()

/** 0 = English, 1 = no language stated, 2 = anything else. */
internal fun languageRank(lang: String?): Int = when {
    lang.isNullOrBlank() -> 1
    lang.equals("en", ignoreCase = true) -> 0
    lang == "00" -> 1
    else -> 2
}

/** Normalises the profile's preferred audio language to fanart's 2-letter `lang` code. */
internal fun fanartPreferredLanguage(tag: String?): String? {
    val clean = tag?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val code = clean.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
    return code.takeIf { it.isNotEmpty() && it != "en" }
}

/** 0 = preferred language, 1 = English, 2 = textless, null = foreign (dropped). */
internal fun fanartSeasonLanguageRank(lang: String?, preferredLanguage: String?): Int? {
    val clean = lang?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val code = clean.substringBefore('-').substringBefore('_')
    val preferred = fanartPreferredLanguage(preferredLanguage)
    return when {
        code.isEmpty() || code == "00" -> 2
        preferred != null && code == preferred -> 0
        code == "en" -> 1
        else -> null
    }
}

/**
 * The poster for exactly [season], or null.
 *
 * fanart's `seasonposter` entries carry a `season` field which can be a NUMBER, a
 * numeric string, or the literal `"all"`. `"all"` is not a season and is
 * excluded; season 0 IS a season (Specials), which is why every comparison here
 * is null-based rather than truthiness-based - `if (season)` would drop Specials.
 *
 * An exact match only, and never foreign: allowed art is profile language,
 * then English, then textless; anything else counts as no poster, so the caller
 * falls through to TMDB. The show's own poster is never substituted - it says
 * nothing about the season.
 */
internal fun fanartSeasonPoster(
    images: List<FanartImage>,
    season: Int,
    preferredLanguage: String? = null
): FanartImage? {
    val matching = images.filter { image ->
        val value = image.season?.trim()?.lowercase(Locale.ROOT)
        val exact = !value.isNullOrBlank() && value != "all" && value.toIntOrNull() == season
        exact && fanartSeasonLanguageRank(image.lang, preferredLanguage) != null
    }
    return matching
        .sortedWith(
            compareBy(
                { fanartSeasonLanguageRank(it.lang, preferredLanguage) ?: Int.MAX_VALUE },
                { -it.likes }
            )
        )
        .firstOrNull()
}

/**
 * A `bigpreview` URL (400px) for thumbs and grids.
 *
 * fanart's full images are 1920x1080 or larger; a 100dp season thumb has no use
 * for one. The preview hosts are the same path with `/fanart/` swapped, so this
 * is a string edit rather than a second request.
 */
internal fun fanartBigPreviewUrl(url: String): String =
    url.replace("/fanart/", "/bigpreview/")

/** The same, at 200px, for anything smaller than a thumb. */
internal fun fanartPreviewUrl(url: String): String =
    url.replace("/fanart/", "/preview/")

/**
 * Percent-encoding for a query value, kept here (rather than through
 * `android.net.Uri`) so the URL builders stay JVM-testable. A fanart key is
 * alphanumeric, so only the general rule matters.
 */
internal fun fanartEncode(value: String): String {
    val out = StringBuilder(value.length + 8)
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val ch = byte.toInt().toChar()
        if (
            ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
            ch == '-' || ch == '_' || ch == '.' || ch == '~'
        ) {
            out.append(ch)
        } else {
            out.append('%')
            out.append(HEX[(byte.toInt() shr 4) and 0xF])
            out.append(HEX[byte.toInt() and 0xF])
        }
    }
    return out.toString()
}

private const val HEX = "0123456789ABCDEF"


/**
 * Counts-only diagnostics for the Fanart Media and landscape-card paths.
 * Never stores URLs or keys: one COPY DIAGNOSTICS line reports the last
 * parsed bundle's artwork counts and the most recent landscape resolve source.
 */
internal object FanartArtTelemetry {
    @Volatile var bannerCount: Int = 0
    @Volatile var thumbCount: Int = 0
    @Volatile var clearartCount: Int = 0
    @Volatile var characterCount: Int = 0
    @Volatile var discCount: Int = 0
    @Volatile var lastLandscapeSource: String = "none"
    private val landscapeCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun noteArt(art: FanartArt?) {
        bannerCount = (art?.banners?.size ?: 0) + (art?.movieArt?.size ?: 0) +
            (art?.seasonBanners?.size ?: 0)
        thumbCount = (art?.thumbs?.size ?: 0) + (art?.seasonThumbs?.size ?: 0)
        clearartCount = art?.clearart?.size ?: 0
        characterCount = art?.characterArt?.size ?: 0
        discCount = art?.discArt?.size ?: 0
    }

    fun noteLandscape(source: String) {
        val normalized = if (source in setOf("override", "banner", "thumb", "tmdb", "addon")) {
            source
        } else {
            "tmdb"
        }
        lastLandscapeSource = normalized
        landscapeCounts.merge(normalized, 1, Int::plus)
    }

    /** Counts of winning landscape sources in this process, so a paste can count strips. */
    fun landscapeCountsLine(): String {
        val order = listOf("override", "thumb", "tmdb", "banner", "addon")
        return "fanart landscape counts " +
            order.joinToString(" ") { key -> "$key=${landscapeCounts[key] ?: 0}" }
    }

    fun line(): String =
        "fanart art banner=$bannerCount thumb=$thumbCount clearart=$clearartCount " +
            "character=$characterCount disc=$discCount landscape=$lastLandscapeSource"

    fun resetForTest() {
        landscapeCounts.clear()
        bannerCount = 0
        thumbCount = 0
        clearartCount = 0
        characterCount = 0
        discCount = 0
        lastLandscapeSource = "none"
    }
}
