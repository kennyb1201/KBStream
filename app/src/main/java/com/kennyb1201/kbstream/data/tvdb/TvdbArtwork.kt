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

/** One artwork row from `GET /series/{id}/artworks` (data.artworks[]). */
internal data class TvdbArtwork(
    val image: String,
    val thumbnail: String? = null,
    val language: String? = null,
    val type: Int = 0,
    val score: Int = 0,
    val includesText: Boolean? = null
)

/** The three series art kinds the app draws. URL strings only: no image pipeline. */
internal data class TvdbArt(
    val poster: String? = null,
    val banner: String? = null,
    val background: String? = null
) {
    val isEmpty: Boolean
        get() = poster == null && banner == null && background == null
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

/** Picks the three series art kinds from one artwork list. */
internal fun pickTvdbArt(
    artworks: List<TvdbArtwork>,
    preferred: String? = null,
    kidsProfile: Boolean = false
): TvdbArt = TvdbArt(
    poster = pickTvdbArtwork(artworks, TVDB_ART_POSTER, preferred, kidsProfile),
    banner = pickTvdbArtwork(artworks, TVDB_ART_BANNER, preferred, kidsProfile),
    background = pickTvdbArtwork(artworks, TVDB_ART_BACKGROUND, preferred, kidsProfile)
)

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
