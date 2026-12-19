package com.kennyb1201.kbstream.data.tvdb

/**
 * TVDB series artwork gap-fill rules (spec 2026-12-14, F4).
 *
 * TVDB is the LAST rung of the chain: TMDB first, Fanart second, TVDB only
 * where both missed. These types and pickers are pure so a JVM test can pin the
 * order, the language preference and the kids-profile rule without a device.
 */

/** TVDB artwork type ids for a series (from /artwork/types; issue #194 confirms 1/2/3). */
internal const val TVDB_ART_BANNER = 1
internal const val TVDB_ART_POSTER = 2
internal const val TVDB_ART_BACKGROUND = 3
internal const val TVDB_ART_ICON = 5
internal const val TVDB_ART_SEASON_POSTER = 7
internal const val TVDB_ART_CLEAR_ART = 22
internal const val TVDB_ART_CLEAR_LOGO = 23

/** Movie artwork type ids (F17): same shapes, different ids in TVDB. */
internal const val TVDB_ART_MOVIE_POSTER = 14
internal const val TVDB_ART_MOVIE_BACKGROUND = 15
internal const val TVDB_ART_MOVIE_BANNER = 16
internal const val TVDB_ART_MOVIE_ICON = 18
internal const val TVDB_ART_MOVIE_CLEAR_ART = 24
internal const val TVDB_ART_MOVIE_CLEAR_LOGO = 25

/** One artwork row from `GET /series/{id}/artworks` (data.artworks[]). */
internal data class TvdbArtwork(
    val image: String,
    val thumbnail: String? = null,
    val language: String? = null,
    val type: Int = 0,
    val score: Int = 0,
    val includesText: Boolean? = null,
    /** TVDB's season id on a season-poster row, when the payload carries one. */
    val seasonId: Int? = null,
    /** A direct season number on the row, if a payload variant carries it. */
    val seasonNumber: Int? = null
)

/** The series art kinds the app draws. URL strings only: no image pipeline. */
internal data class TvdbArt(
    val poster: String? = null,
    val banner: String? = null,
    val background: String? = null,
    /** F16: clearlogo, joined last after Fanart/TMDB for hero, splash and Detail. */
    val clearLogo: String? = null,
    /** F16: clearart/icon fallback. */
    val clearArt: String? = null
) {
    val isEmpty: Boolean
        get() = poster == null && banner == null && background == null &&
            clearLogo == null && clearArt == null
}

/**
 * The language rank for TVDB artwork, matching the app's English-first art
 * rules: preferred language first, then textless (no language), then English,
 * then anything else.
 *
 * [preferred] is a TVDB 3-letter code (or blank for the app default "eng").
 */
internal fun tvdbArtLanguageRank(language: String?, preferred: String?): Int {
    val lang = language?.trim()?.lowercase().orEmpty()
    val pref = preferred?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "eng"
    return when {
        lang.isEmpty() || lang == "00" || lang == "null" -> 1
        lang == pref -> 0
        lang == "eng" -> 2
        else -> 3
    }
}

/**
 * Kids profiles get only clean, language-safe art: the preferred language,
 * textless, or English. Foreign-language artwork is dropped, and artwork that
 * carries burned-in text is ranked behind textless art (spec 2026-12-14, F4:
 * "respect kids profile art rules and language preference where artwork
 * carries language").
 */
internal fun tvdbArtworkAllowed(artwork: TvdbArtwork, preferred: String?, kidsProfile: Boolean): Boolean {
    if (!kidsProfile) return true
    return tvdbArtLanguageRank(artwork.language, preferred) <= 2
}

/**
 * Picks the best TVDB artwork URL for [type].
 *
 * Ranked by language preference, then textless before text-bearing, then
 * score. [kidsProfile] filters foreign-language art and prefers clean art.
 */
internal fun pickTvdbArtwork(
    artworks: List<TvdbArtwork>,
    type: Int,
    preferred: String? = null,
    kidsProfile: Boolean = false
): String? =
    artworks
        .asSequence()
        .filter { it.type == type && it.image.isNotBlank() }
        .filter { tvdbArtworkAllowed(it, preferred, kidsProfile) }
        .sortedWith(
            compareBy<TvdbArtwork> { tvdbArtLanguageRank(it.language, preferred) }
                .thenBy { if (kidsProfile && it.includesText == true) 1 else 0 }
                .thenByDescending { it.score }
        )
        .map { it.image }
        .firstOrNull()

/**
 * Filters TVDB season poster URLs to those whose language is proven allowed.
 *
 * Allowed is the same language rule as TVDB artwork, with the foreign drop
 * applied to every profile on this leg: preferred > textless > English, and a
 * foreign or unprovable row is dropped (caption-only). A type-7 row carrying a
 * season id/number is picked through [pickTvdbArtwork]; otherwise the season's
 * `seasons[].image` is joined to `artworks[]` by exact image URL, and an
 * unmatched or foreign URL is dropped. Season 0 (Specials) is a real season.
 */
internal fun allowedTvdbSeasonPosters(
    seasonImages: Map<Int, String>,
    artworks: List<TvdbArtwork>,
    preferred: String? = null,
    seasonIds: Map<Int, Int> = emptyMap()
): Map<Int, String> {
    if (seasonImages.isEmpty() || artworks.isEmpty()) return emptyMap()
    val out = LinkedHashMap<Int, String>()
    seasonImages.forEach { (season, rawImage) ->
        val image = rawImage.trim()
        if (image.isEmpty()) return@forEach
        val seasonId = seasonIds[season]
        val tied = artworks.filter { art ->
            art.type == TVDB_ART_SEASON_POSTER &&
                ((seasonId != null && art.seasonId == seasonId) ||
                    art.seasonNumber == season)
        }
        if (tied.isNotEmpty()) {
            val picked = pickTvdbArtwork(
                artworks = tied,
                type = TVDB_ART_SEASON_POSTER,
                preferred = preferred,
                kidsProfile = true
            )
            if (picked != null) out[season] = picked
        } else {
            val matched = artworks.filter { it.image.trim() == image }
            val picked = matched
                .filter { tvdbArtLanguageRank(it.language, preferred) <= 2 }
                .sortedWith(
                    compareBy<TvdbArtwork> { tvdbArtLanguageRank(it.language, preferred) }
                        .thenBy { if (it.includesText == true) 1 else 0 }
                        .thenByDescending { it.score }
                )
                .firstOrNull()
            if (picked != null) out[season] = image
        }
    }
    return out
}

/** Picks the series art kinds from one artwork list. */
internal fun pickTvdbArt(
    artworks: List<TvdbArtwork>,
    preferred: String? = null,
    kidsProfile: Boolean = false,
    movie: Boolean = false
): TvdbArt {
    fun of(type: Int) = pickTvdbArtwork(artworks, type, preferred, kidsProfile)
    return if (movie) {
        TvdbArt(
            poster = of(TVDB_ART_MOVIE_POSTER),
            banner = of(TVDB_ART_MOVIE_BANNER),
            background = of(TVDB_ART_MOVIE_BACKGROUND),
            clearLogo = of(TVDB_ART_MOVIE_CLEAR_LOGO),
            clearArt = of(TVDB_ART_MOVIE_CLEAR_ART) ?: of(TVDB_ART_MOVIE_ICON)
        )
    } else {
        TvdbArt(
            poster = of(TVDB_ART_POSTER),
            banner = of(TVDB_ART_BANNER),
            background = of(TVDB_ART_BACKGROUND),
            clearLogo = of(TVDB_ART_CLEAR_LOGO),
            clearArt = of(TVDB_ART_CLEAR_ART) ?: of(TVDB_ART_ICON)
        )
    }
}

/** F16 last-rung picker for a clearlogo: existing sources first, TVDB last. */
internal fun tvdbClearLogoFallback(fanart: String?, tmdb: String?, tvdb: String?): String? =
    tvdbArtFallback(tmdb, fanart, tvdb)

/**
 * The last-rung rule (spec 2026-12-14, F4): existing sources win, TVDB is only
 * used when both TMDB and Fanart missed.
 */
internal fun tvdbArtFallback(tmdb: String?, fanart: String?, tvdb: String?): String? =
    tmdb?.takeIf { it.isNotBlank() }
        ?: fanart?.takeIf { it.isNotBlank() }
        ?: tvdb?.takeIf { it.isNotBlank() }

/** Maps a BCP-47-ish app language tag to TVDB's 3-letter code (common set). */
internal fun tvdbArtLanguage(contextLanguage: String?): String? {
    val tag = contextLanguage?.trim()?.lowercase().orEmpty().substringBefore('-')
    if (tag.isEmpty()) return null
    if (tag.length == 3) return tag
    return when (tag) {
        "en" -> "eng"
        "es" -> "spa"
        "fr" -> "fre"
        "de" -> "ger"
        "it" -> "ita"
        "pt" -> "por"
        "ja" -> "jpn"
        "ko" -> "kor"
        "zh" -> "zho"
        "ru" -> "rus"
        "nl" -> "nld"
        "sv" -> "swe"
        "pl" -> "pol"
        "tr" -> "tur"
        "ar" -> "ara"
        "hi" -> "hin"
        else -> tag
    }
}
