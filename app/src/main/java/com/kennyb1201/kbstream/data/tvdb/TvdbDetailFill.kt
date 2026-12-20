package com.kennyb1201.kbstream.data.tvdb

import com.kennyb1201.kbstream.data.tmdb.TmdbDetail
import com.kennyb1201.kbstream.data.tmdb.TmdbEpisodeAirInfo
import com.kennyb1201.kbstream.data.tmdb.TmdbGenre
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDateEntry
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDates
import com.kennyb1201.kbstream.data.tmdb.TmdbMovieReleaseDatesResult
import com.kennyb1201.kbstream.data.tmdb.TmdbNetwork
import com.kennyb1201.kbstream.data.tmdb.TmdbProductionCompany
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRating
import com.kennyb1201.kbstream.data.tmdb.TmdbTvContentRatings
import com.kennyb1201.kbstream.data.tmdb.TmdbVideo
import com.kennyb1201.kbstream.data.tmdb.TmdbVideos
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.data.tmdb.certificationUsOnly

/**
 * Applies the TVDB extended record to the Detail title model, gap-fill only
 * (spec 2026-12-14, F7/F8/F9/F13/F14/F15/F16/F17/F21).
 *
 * The whole result is a copy of the TMDB detail: every non-blank TMDB value is
 * retained, TVDB fills only blanks, and the kids rating is the one place where
 * the strictest known value wins (F7). The server's TMDB model stays the shape
 * the two Detail screens already draw, so no new screen data path is needed.
 */
internal fun applyTvdbExtrasToDetail(
    detail: TmdbDetail,
    extras: TvdbSeriesExtras?,
    language: String?,
    isMovie: Boolean,
    region: String = AppRegion.DEFAULT
): TmdbDetail {
    if (extras == null) return detail

    val tvdbLang = tvdbTranslationLanguage(language)
    val translation = tvdbTranslationGap(
        tmdbName = detail.name ?: detail.title,
        tmdbOverview = detail.overview,
        translations = extras.translations,
        language = tvdbLang
    )

    val name = when {
        isMovie -> detail.title ?: translation?.name ?: detail.name
        else -> detail.name ?: translation?.name ?: extras.name
    }
    val title = if (isMovie) {
        detail.title ?: translation?.name ?: extras.name
    } else {
        detail.title
    }
    val overview = detail.overview?.takeIf { it.isNotBlank() }
        ?: translation?.overview
        ?: extras.overview?.takeIf { it.isNotBlank() }

    val genres = if (detail.genres.isNotEmpty()) {
        detail.genres
    } else {
        tvdbChipNames(extras.genres).mapIndexed { index, value ->
            TmdbGenre(id = -(index + 1), name = value)
        }
    }
    val networks = if (detail.networks.isNotEmpty()) {
        detail.networks
    } else {
        tvdbChipNames(extras.networks).mapIndexed { index, value ->
            TmdbNetwork(id = -(index + 1), name = value)
        }
    }
    val companies = if (detail.productionCompanies.isNotEmpty()) {
        detail.productionCompanies
    } else {
        tvdbChipNames(extras.studios).mapIndexed { index, value ->
            TmdbProductionCompany(id = -(index + 1), name = value)
        }
    }

    val originalLanguage = tvdbGapText(detail.originalLanguage, extras.originalLanguage)
        ?: detail.originalLanguage
    val originCountries = if (detail.originCountries.isNotEmpty()) {
        detail.originCountries
    } else {
        extras.originalCountry?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(it) }
            ?: detail.originCountries
    }
    val firstAirDate = tvdbGapText(detail.firstAirDate, extras.firstAired) ?: detail.firstAirDate
    val releaseDate = if (isMovie) {
        tvdbGapText(detail.releaseDate, extras.firstAired) ?: detail.releaseDate
    } else {
        detail.releaseDate
    }
    val status = tvdbStatusFill(detail.status, extras.status) ?: detail.status

    val nextEpisode = if (!isMovie) {
        tvdbAirInfoFill(detail.nextEpisodeToAir, extras.nextAired) ?: detail.nextEpisodeToAir
    } else {
        detail.nextEpisodeToAir
    }
    val lastEpisode = if (!isMovie) {
        tvdbAirInfoFill(detail.lastEpisodeToAir, extras.lastAired) ?: detail.lastEpisodeToAir
    } else {
        detail.lastEpisodeToAir
    }

    // F15: TVDB trailers join only when TMDB/YouTube has no trailer at all.
    val existingVideos = detail.videos?.results.orEmpty()
    val videos = tvdbTrailerFallback(existingVideos, extras.trailers, tvdbLang)
    val updatedVideos = if (videos != existingVideos) TmdbVideos(results = videos) else detail.videos

    // F7: the strictest known US rating wins; TVDB adds or replaces the US
    // entry only where its rating is stricter than the existing one.
    val rating = tvdbStrictestRating(
        detail.certificationUsOnly(isMovie = isMovie, region = region),
        extras.contentRatings
    )
    var contentRatings = detail.contentRatings
    var releaseDates = detail.releaseDates
    val tvdbRating = rating?.takeIf { it.source == "tvdb" }
    if (tvdbRating != null) {
        if (isMovie) {
            val results = detail.releaseDates?.results.orEmpty()
            val hasUs = results.any { it.iso31661 == "US" }
            val updated = if (hasUs) {
                results.map { row ->
                    if (row.iso31661 != "US") {
                        row
                    } else if (row.releaseDates.isEmpty()) {
                        row.copy(
                            releaseDates = listOf(
                                TmdbMovieReleaseDateEntry(certification = tvdbRating.rating)
                            )
                        )
                    } else {
                        row.copy(
                            releaseDates = row.releaseDates.mapIndexed { index, entry ->
                                if (index == 0) entry.copy(certification = tvdbRating.rating) else entry
                            }
                        )
                    }
                }
            } else {
                results + TmdbMovieReleaseDatesResult(
                    iso31661 = "US",
                    releaseDates = listOf(TmdbMovieReleaseDateEntry(certification = tvdbRating.rating))
                )
            }
            releaseDates = TmdbMovieReleaseDates(results = updated)
        } else {
            val results = detail.contentRatings?.results.orEmpty()
            val hasUs = results.any { it.iso31661 == "US" }
            val updated = if (hasUs) {
                results.map { row ->
                    if (row.iso31661 == "US") {
                        row.copy(rating = tvdbRating.rating)
                    } else {
                        row
                    }
                }
            } else {
                results + TmdbTvContentRating(iso31661 = "US", rating = tvdbRating.rating)
            }
            contentRatings = TmdbTvContentRatings(results = updated)
        }
    }

    // F19: cast portraits fill only where TMDB has no profile_path.
    val existingCast = detail.credits?.cast
    val filledCast = existingCast?.map { member ->
        if (!member.profilePath.isNullOrBlank()) {
            member
        } else {
            val tvdbImage = tvdbPersonImageFor(member.name, extras.characters)
            if (tvdbImage != null && tvdbImage != member.tvdbImageUrl) {
                member.copy(tvdbImageUrl = tvdbImage)
            } else {
                member
            }
        }
    }
    val credits = if (existingCast != null && filledCast != null && filledCast != existingCast) {
        detail.credits?.copy(cast = filledCast)
    } else {
        detail.credits
    }

    return detail.copy(
        name = name,
        title = title,
        overview = overview,
        genres = genres,
        networks = networks,
        productionCompanies = companies,
        originalLanguage = originalLanguage,
        originCountries = originCountries,
        firstAirDate = firstAirDate,
        releaseDate = releaseDate,
        status = status,
        nextEpisodeToAir = nextEpisode,
        lastEpisodeToAir = lastEpisode,
        videos = updatedVideos,
        credits = credits,
        contentRatings = contentRatings,
        releaseDates = releaseDates
    )
}

// ── F15: trailer fallback (needs the TMDB video model) ────────────────────

/**
 * F15: TVDB's trailer joins the video list only when TMDB/YouTube has no
 * usable trailer. Existing videos stay in place and order; TVDB's is appended.
 */
internal fun tvdbTrailerFallback(
    tmdbVideos: List<TmdbVideo>,
    trailers: List<TvdbTrailerLink>,
    language: String? = null
): List<TmdbVideo> {
    val hasYoutubeTrailer = tmdbVideos.any {
        it.key.isNotBlank() && it.site.equals("YouTube", ignoreCase = true)
    }
    if (hasYoutubeTrailer) return tmdbVideos
    val picked = pickTvdbTrailer(trailers, language) ?: return tmdbVideos
    val key = tvdbTrailerYoutubeKey(picked.url) ?: return tmdbVideos
    return tmdbVideos + TmdbVideo(
        key = key,
        site = "YouTube",
        type = "Trailer",
        name = picked.name.takeIf { it.isNotBlank() } ?: "Trailer"
    )
}

// ── F9: next/last aired gap-fill helper (needs the TMDB air model) ────────

/** Copies an air info with TVDB's date when the existing one has no date. */
internal fun tvdbAirInfoFill(
    existing: TmdbEpisodeAirInfo?,
    tvdbDate: String?
): TmdbEpisodeAirInfo? {
    val date = tvdbGapText(existing?.airDate, tvdbDate) ?: return null
    return (existing ?: TmdbEpisodeAirInfo()).copy(airDate = date)
}

/** F14: the TVDB score shown as an extra Detail-only chip when present. */
internal fun tvdbDetailScore(extras: TvdbSeriesExtras?): Double? =
    tvdbScoreValue(extras?.score)

/** F20: the binge estimate label from episode runtimes (TMDB first, TVDB fill). */
internal fun tvdbBingeLabelFor(episodes: List<TvdbBingeEpisode>): String? =
    tvdbBingeEstimateLabel(tvdbBingeEstimate(episodes))
