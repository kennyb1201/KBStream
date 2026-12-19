package com.kennyb1201.kbstream.data.tvdb

/**
 * Extended TVDB record data used by the gap-fill features (spec 2026-12-14,
 * F7-F21).
 *
 * Every field is optional: TVDB leaves many of them empty, and a missing value
 * must never replace what TMDB, Fanart or Simkl already gave the screen. No
 * credential, key or PIN is ever stored or logged here.
 */

/** One per-country content rating from TVDB (`contentRatings[]`). */
internal data class TvdbContentRating(
    val country: String,
    val rating: String,
    val contentType: String? = null
)

/** One alternative title (`aliases[]`). */
internal data class TvdbAlias(
    val name: String,
    val language: String? = null
)

/** One trailer link (`trailers[]`). */
internal data class TvdbTrailerLink(
    val name: String,
    val url: String,
    val language: String? = null,
    val runtime: Int? = null
)

/**
 * One character/actor row. [name] is the character or role label, [personName]
 * the actor's name; [image] is TVDB's person image URL, used only where the
 * existing TMDB actor image is missing (F19).
 */
internal data class TvdbCharacterCredit(
    val name: String,
    val personName: String,
    val peopleType: String? = null,
    val image: String? = null,
    val peopleId: Int? = null
)

/** One translation entry (`translations.nameTranslations[]` / `overviewTranslations[]`). */
internal data class TvdbTranslation(
    val language: String,
    val name: String? = null,
    val overview: String? = null
)

/** The extended episode fields F9/F11/F19 need (`GET /episodes/{id}/extended`). */
internal data class TvdbEpisodeExtras(
    val finaleType: String? = null,
    val characters: List<TvdbCharacterCredit> = emptyList(),
    val crewNames: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val contentRatings: List<TvdbContentRating> = emptyList(),
    val translations: List<TvdbTranslation> = emptyList()
)

/**
 * One series' (or movie's) extended record: the parts F7-F21 gap-fill from.
 *
 * [mediaType] is "series" or "movie". [seasonImages] is season number -> TVDB
 * season poster URL; [artworks] carries the TVDB artwork rows including the
 * clearlogo/banner/background types (F16).
 */
internal data class TvdbSeriesExtras(
    val tvdbId: Int,
    val mediaType: String,
    val name: String? = null,
    val overview: String? = null,
    val score: Double? = null,
    val status: String? = null,
    val firstAired: String? = null,
    val lastAired: String? = null,
    val nextAired: String? = null,
    val originalCountry: String? = null,
    val originalLanguage: String? = null,
    val year: Int? = null,
    val runtime: Int? = null,
    val aliases: List<TvdbAlias> = emptyList(),
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val networks: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val contentRatings: List<TvdbContentRating> = emptyList(),
    val trailers: List<TvdbTrailerLink> = emptyList(),
    val characters: List<TvdbCharacterCredit> = emptyList(),
    val seasonImages: Map<Int, String> = emptyMap(),
    /** Season number -> TVDB season id, for joining type-7 artwork rows. */
    val seasonIds: Map<Int, Int> = emptyMap(),
    val translations: List<TvdbTranslation> = emptyList(),
    val remoteTmdbId: Int? = null,
    val remoteImdbId: String? = null,
    val artworks: List<TvdbArtwork> = emptyList()
)

/** One row of a curated TVDB list (`/lists/{id}/extended`). */
internal data class TvdbListEntry(
    val tvdbId: Int,
    val mediaType: String,
    val name: String? = null,
    val order: Int = 0
)

/** A TVDB list and its entities, in list order. */
internal data class TvdbListData(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val entries: List<TvdbListEntry> = emptyList()
)

/** One resolved list row: the add-on key style `tvdb:<id>` + the TMDB id. */
internal data class TvdbListResolvedRow(
    val tvdbId: Int,
    val mediaType: String,
    val tmdbId: Int,
    val name: String?
) {
    /** The add-on row key style other TVDB-keyed rows use (F3/F18). */
    val addonKey: String get() = "tvdb:$tvdbId"
}

/** A cached extended record with the time it was stored. */
internal data class TvdbExtrasCacheEntry(
    val raw: String,
    val atMs: Long
)
