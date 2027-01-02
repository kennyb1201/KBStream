package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.crew.ACTOR_CREW_JOB_ORDER
import com.kennyb1201.kbstream.data.crew.CANONICAL_CREW_JOB_ORDER
import com.kennyb1201.kbstream.data.crew.canonicalCrewJob
import com.kennyb1201.kbstream.data.crew.isWriterFamilyJob
import com.kennyb1201.kbstream.data.format.DateFormats
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.time.LocalDate
import java.util.Locale

@JsonClass(generateAdapter = true)
data class TmdbBasic(
    val id: Int,
    val title: String? = null,
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbFindResponse(
    @Json(name = "movie_results") val movieResults: List<TmdbBasic> = emptyList(),
    @Json(name = "tv_results") val tvResults: List<TmdbBasic> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCastMember(
    val id: Int,
    val name: String,
    val character: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null,
    // Billing order from TMDB detail credits (0 = top billed). Optional so
    // every other parse site keeps working without it.
    val order: Int? = null,
    // F19 (spec 2026-12-14): TVDB's person image URL, set only when TMDB has
    // no profile_path. Local-only field; never sent to TMDB.
    val tvdbImageUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCrewMember(
    val id: Int,
    val name: String,
    val job: String? = null,
    val department: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCredits(
    val cast: List<TmdbCastMember> = emptyList(),
    val crew: List<TmdbCrewMember> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCompanyImages(
    val id: Int = 0,
    val logos: List<TmdbCompanyLogo> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCompanyLogo(
    @Json(name = "file_path") val filePath: String? = null,
    @Json(name = "iso_639_1") val iso6391: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    val width: Int? = null,
    // Needed to spot the junk stubs: TNT's network entry is a single 1x1
    // pixel, which a width-only check cannot tell from a wide banner.
    val height: Int? = null
)

/** /watch/providers/{movie|tv} — the US registry of streaming services. */
@JsonClass(generateAdapter = true)
data class TmdbWatchProviderList(
    val results: List<TmdbWatchProviderEntry> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbWatchProviderEntry(
    @Json(name = "provider_id") val providerId: Int = 0,
    @Json(name = "provider_name") val providerName: String? = null,
    @Json(name = "logo_path") val logoPath: String? = null,
    @Json(name = "display_priority") val displayPriority: Int = Int.MAX_VALUE
)

/** /{movie|tv}/{id}/watch/providers — a country map of that title's availability. */
@JsonClass(generateAdapter = true)
data class TmdbWatchProvidersResponse(
    val results: Map<String, TmdbWatchProviderRegion?> = emptyMap()
)

@JsonClass(generateAdapter = true)
data class TmdbWatchProviderRegion(
    val link: String? = null,
    val flatrate: List<TmdbWatchProviderEntry?>? = null,
    val free: List<TmdbWatchProviderEntry?>? = null,
    val ads: List<TmdbWatchProviderEntry?>? = null,
    val rent: List<TmdbWatchProviderEntry?>? = null,
    val buy: List<TmdbWatchProviderEntry?>? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCompanyDetail(
    val id: Int = 0,
    val name: String? = null,
    val description: String? = null,
    val headquarters: String? = null,
    @Json(name = "origin_country") val originCountry: String? = null,
    @Json(name = "logo_path") val logoPath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbVideo(
    val key: String,
    val site: String,
    val type: String,
    val name: String? = null,
    val thumbnail: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbVideos(
    val results: List<TmdbVideo> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbProductionCompany(
    val id: Int,
    val name: String,
    @Json(name = "logo_path") val logoPath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbNetwork(
    val id: Int,
    val name: String,
    @Json(name = "logo_path") val logoPath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbRecommendationItem(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    // Card art + copy for the player's because-you-watched panel.
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "overview") val overview: String? = null,
    // Year + rating for Detail screen poster captions (TMDB sends both).
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    // Formats have to be separable: a recommendation row for a scripted
    // series should not surface talk shows (see UNSCRIPTED_TV_GENRES).
    @Json(name = "genre_ids") val genreIds: List<Int>? = null,
    // The title's original language, for the profile's only-show-language rule.
    @Json(name = "original_language") val originalLanguage: String? = null,
    // The blend's one-line reason for this pick ("Directed by ...", "Similar
    // theme: heist", "Same series"). Detail's More Like This rail is filled by
    // RecommendationBlend now, and this is the field that carries the rendered
    // label from the blend to the card. TMDB's own payload never sends it.
    val reason: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbRecommendations(
    val results: List<TmdbRecommendationItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbSeasonSummary(
    @Json(name = "season_number") val seasonNumber: Int,
    val name: String? = null,
    @Json(name = "episode_count") val episodeCount: Int? = null,
    // Premiere date of the season ("yyyy-MM-dd"). Seasons whose air_date is
    // in the future are announced-but-unreleased (e.g. Silo S4); the detail
    // screen dims their chips and shows a "Premieres <date>" note instead of
    // an empty episode list.
    @Json(name = "air_date") val airDate: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbAuthorDetails(
    val rating: Double? = null
)

@JsonClass(generateAdapter = true)
data class TmdbImageAsset(
    @Json(name = "file_path") val filePath: String? = null,
    @Json(name = "iso_639_1") val iso6391: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    val width: Int? = null,
    val height: Int? = null
)

@JsonClass(generateAdapter = true)
data class TmdbImagesResponse(
    val logos: List<TmdbImageAsset> = emptyList(),
    val posters: List<TmdbImageAsset> = emptyList(),
    val backdrops: List<TmdbImageAsset> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbReview(
    val id: String,
    val author: String,
    @Json(name = "author_details") val authorDetails: TmdbAuthorDetails? = null,
    val content: String,
    @Json(name = "created_at") val createdAt: String? = null,
    // Lets a review source flag a write-up as spoiler-bearing; TMDB reviews
    // never do, so it defaults false there. Spoiler-flagged reviews render a
    // click-to-reveal gate instead of their text until the user opts in.
    val spoiler: Boolean = false,
    // D1/D5: helpful signal (Trakt likes) and the sources that carry the card.
    val likes: Int = 0,
    val replies: Int = 0,
    val sources: List<String> = emptyList(),
    val own: Boolean = false,
    // G2: source language for the labelled English fallback. Null means the
    // page came from the app-language request (the normal path).
    val language: String? = null,
    // Reviews language fence (Batch A2): conservative on-device detection for
    // rows whose source gives no language (Trakt, and TMDB free text). Null
    // means short or ambiguous text, which the filter keeps.
    val detectedLanguage: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbReviews(
    val results: List<TmdbReview> = emptyList(),
    // Pagination info for the standalone reviews endpoint — the detail
    // payload only ever bundles page 1, so fetching pages 2..totalPages
    // yields every remaining user review for popular titles.
    val page: Int? = null,
    @Json(name = "total_pages") val totalPages: Int? = null,
    @Json(name = "total_results") val totalResults: Int? = null
)

@JsonClass(generateAdapter = true)
data class TmdbGenre(
    val id: Int,
    val name: String
)

@JsonClass(generateAdapter = true)
data class TmdbKeyword(
    val id: Int,
    val name: String
)

// Keyword-discover page (movie/tv discover with_keywords=): powers the
// "same vibe" tier of the player's because-you-watched blend.
@JsonClass(generateAdapter = true)
data class TmdbKeywordDiscoverItem(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    val overview: String? = null,
    @Json(name = "original_language") val originalLanguage: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbKeywords(
    val keywords: List<TmdbKeyword> = emptyList(),
    val results: List<TmdbKeyword> = emptyList()
)

/**
 * TMDB TV genre ids for unscripted / variety formats: news, reality, soap,
 * talk. Cast members of a scripted show guest on these constantly and they
 * are perpetually airing, so they out-popularize — and get recommended
 * above — everything an actor is actually known for.
 */
val UNSCRIPTED_TV_GENRES = setOf(10763, 10764, 10766, 10767)

/**
 * Whether a suggestion is the same kind of show as the title it was
 * generated for. A nightly talk show is not "more like this" for a scripted
 * series, so unscripted formats are dropped — unless the title being
 * suggested from IS itself unscripted, where they are exactly the right
 * answer. Used by the Detail screen's "More Like This" row and the player's
 * because-you-watched blend.
 */
fun keepRecommendedGenre(
    genreIds: List<Int>?,
    parentIsUnscripted: Boolean
): Boolean = parentIsUnscripted || genreIds.orEmpty().none { it in UNSCRIPTED_TV_GENRES }

fun TmdbKeywords?.list(): List<TmdbKeyword> =
    this?.keywords?.takeIf { it.isNotEmpty() } ?: this?.results.orEmpty()

@JsonClass(generateAdapter = true)
data class TmdbEpisodeAirInfo(
    @Json(name = "season_number") val seasonNumber: Int? = null,
    @Json(name = "episode_number") val episodeNumber: Int? = null,
    @Json(name = "air_date") val airDate: String? = null,
    /** Episode title ("Lights Out"), when TMDB has one for the unaired ep. */
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbMovieReleaseDateEntry(
    val certification: String? = null,
    @Json(name = "iso_639_1") val iso6391: String? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    val type: Int? = null
)

@JsonClass(generateAdapter = true)
data class TmdbMovieReleaseDatesResult(
    @Json(name = "iso_3166_1") val iso31661: String,
    @Json(name = "release_dates") val releaseDates: List<TmdbMovieReleaseDateEntry> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbMovieReleaseDates(
    val results: List<TmdbMovieReleaseDatesResult> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbTvContentRating(
    @Json(name = "iso_3166_1") val iso31661: String,
    val rating: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbTvContentRatings(
    val results: List<TmdbTvContentRating> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbDetail(
    val id: Int,
    val title: String? = null,
    val name: String? = null,

    @Json(name = "poster_path")
    val posterPath: String? = null,

    @Json(name = "backdrop_path")
    val backdropPath: String? = null,

    // Added: shared movie/TV description and audience rating data.
    val overview: String? = null,

    @Json(name = "vote_average")
    val voteAverage: Double? = null,

    @Json(name = "vote_count")
    val voteCount: Int? = null,

    // Movie duration, in minutes.
    val runtime: Int? = null,

    // TV episode durations, in minutes.
    @Json(name = "episode_run_time")
    val episodeRunTime: List<Int> = emptyList(),

    @Json(name = "original_language")
    val originalLanguage: String? = null,

    @Json(name = "origin_country")
    val originCountries: List<String> = emptyList(),

    val budget: Long? = null,
    val revenue: Long? = null,

    @Json(name = "release_date")
    val releaseDate: String? = null,

    @Json(name = "first_air_date")
    val firstAirDate: String? = null,

    @Json(name = "production_companies")
    val productionCompanies: List<TmdbProductionCompany> = emptyList(),

val networks: List<TmdbNetwork> = emptyList(),

@Json(name = "number_of_seasons")
val numberOfSeasons: Int? = null,

@Json(name = "number_of_episodes")
val numberOfEpisodes: Int? = null,

val seasons: List<TmdbSeasonSummary> = emptyList(),
    val credits: TmdbCredits? = null,
    val videos: TmdbVideos? = null,
    val recommendations: TmdbRecommendations? = null,
    val reviews: TmdbReviews? = null,
    val genres: List<TmdbGenre> = emptyList(),
    val keywords: TmdbKeywords? = null,
    val images: TmdbImagesResponse? = null,
    val awards: String? = null,
    val tagline: String? = null,

    @Json(name = "belongs_to_collection")
    val belongsToCollection: TmdbCollectionRef? = null,

    @Json(name = "next_episode_to_air")
    val nextEpisodeToAir: TmdbEpisodeAirInfo? = null,

    @Json(name = "last_episode_to_air")
    val lastEpisodeToAir: TmdbEpisodeAirInfo? = null,

    @Json(name = "release_dates")
    val releaseDates: TmdbMovieReleaseDates? = null,

    @Json(name = "content_ratings")
    val contentRatings: TmdbTvContentRatings? = null,

    val status: String? = null,

    /** Appended external ids: the TVDB twin for Fanart's TV id space. */
    @Json(name = "external_ids")
    val externalIds: TmdbExternalIds? = null,

    /** Spoken languages, parsed defensively; old cached payloads decode empty. */
    @Json(name = "spoken_languages")
    val spokenLanguages: List<TmdbSpokenLanguage> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbSpokenLanguage(
    @Json(name = "iso_639_1") val iso6391: String? = null,
    @Json(name = "english_name") val englishName: String? = null,
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbExternalIds(
    @Json(name = "imdb_id") val imdbId: String? = null,
    /**
     * The TVDB id of the same title, in the SAME response as [imdbId].
     *
     * Read so a history read can cover the `tvdb:<n>` flavor add-ons file
     * rows under (see `localHistoryParentIdsForShow`). TMDB sends this as a
     * JSON NUMBER, not a string: typed as an Int deliberately, because a
     * String field would make Moshi throw on every title and take the
     * `imdb_id` beside it down with the parse.
     */
    @Json(name = "tvdb_id") val tvdbId: Int? = null
)

@JsonClass(generateAdapter = true)
data class TmdbPersonCredit(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    // Actor Batch G4: person credits already carry the backdrop path, so the
    // Actor header no longer needs a serial detail fetch to paint its still.
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "media_type") val mediaType: String? = null,
    val character: String? = null,
    // Actor Batch H2: role winner inside a multi-role series credit. TMDB
    // already sends this on combined_credits; it is parsed so the main role
    // (most episodes) wins the card instead of the alphabetically first one.
    @Json(name = "episode_count") val episodeCount: Int? = null,
    val job: String? = null,
    val department: String? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    val popularity: Double? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "vote_count") val voteCount: Int? = null,
    // Talk / news / reality / soap. "Because you watched Ted Lasso" filled up
    // with talk shows before this was parsed: cast members guest on them, and
    // nothing on TMDB out-popularizes a nightly talk show, so the cast tier's
    // "top works by popularity" returned The Tonight Show.
    @Json(name = "genre_ids") val genreIds: List<Int>? = null,
    @Json(name = "original_language") val originalLanguage: String? = null,
    // Actor Batch B: canonical crew jobs after one-card-per-title merging
    // (never sent by TMDB; defaults empty on every API payload).
    @Json(name = "crew_jobs") val crewJobs: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCombinedCredits(
    val cast: List<TmdbPersonCredit> = emptyList(),
    val crew: List<TmdbPersonCredit> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbPersonDetail(
    val id: Int,
    val name: String,
    val biography: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    @Json(name = "place_of_birth") val placeOfBirth: String? = null,
    @Json(name = "known_for_department") val knownForDepartment: String? = null,
    @Json(name = "also_known_as") val alsoKnownAs: List<String> = emptyList(),
    @Json(name = "combined_credits") val combinedCredits: TmdbCombinedCredits? = null
)

@JsonClass(generateAdapter = true)
data class TmdbDiscoverItem(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    // Available on discover responses; used by KB folder rails for the
    // FOLLOW_LAYOUT hero fallback when the folder ships no hero art.
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    // Parsed so studio/tag rails can caption posters with year + rating
    // (TMDB sends both on every discover response).
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    // Evidence that an entry is a real catalog row rather than a placeholder,
    // which is what the rail artwork gate needs when TMDB has no poster for
    // it - see hasSomethingToDraw in TmdbRepository. Both ride on every
    // discover response, so parsing them costs nothing extra.
    val overview: String? = null,
    @Json(name = "vote_count") val voteCount: Int? = null,
    // Original language of the title. Every TMDB list endpoint carries it, so
    // it costs nothing to parse and it is what lets the guest rails' English
    // filter reach the FEEDS (/tv/on_the_air, /trending/*/week) - those have
    // no server-side with_original_language parameter, so they can only be
    // filtered on this side (see TmdbRepository.browseLanguage).
    @Json(name = "original_language") val originalLanguage: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbDiscoverResponse(
    val results: List<TmdbDiscoverItem> = emptyList()
)

/**
 * Response for /list/{id}: the item payload has the same shape as a
 * discover response (KB "LIST" sources point at TMDB list ids).
 */
@JsonClass(generateAdapter = true)
data class TmdbListDetailResponse(
    val id: Int? = null,
    val name: String? = null,
    val results: List<TmdbDiscoverItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbEpisode(
    @Json(name = "episode_number") val episodeNumber: Int,
    val name: String? = null,
    val overview: String? = null,
    @Json(name = "still_path") val stillPath: String? = null,
    val runtime: Int? = null,
    @Json(name = "air_date") val airDate: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "vote_count") val voteCount: Int? = null,
    /** TMDB's finale marker values, e.g. "mid_season", "season", "series". */
    @Json(name = "episode_type") val episodeType: String? = null,
    /** Raw guest_stars[]; normalise with [normalizedEpisodeGuestStars]. Nullable so null/missing parse. */
    @Json(name = "guest_stars") val guestStars: List<TmdbEpisodeGuestStar>? = null,
    /** Raw crew[]; normalise with [normalizedEpisodeCrew]. Nullable so null/missing parse. */
    val crew: List<TmdbEpisodeCrewMember>? = null
)

/**
 * One TMDB season-payload guest star entry, kept nullable on the wire so one
 * malformed row cannot fail the whole season response. [normalizedEpisodeGuestStars]
 * drops entries without a person id and name.
 */
@JsonClass(generateAdapter = true)
data class TmdbEpisodeGuestStar(
    val id: Int? = null,
    val name: String? = null,
    val character: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null,
    val order: Int? = null
)

/** One TMDB season-payload crew entry; nullable for the same defensive reason. */
@JsonClass(generateAdapter = true)
data class TmdbEpisodeCrewMember(
    val id: Int? = null,
    val name: String? = null,
    val job: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null
)

/**
 * Normalised episode crew credit: only Director and Writer jobs survive, one
 * row per person, job labels merged in Director-before-Writer order.
 */
@JsonClass(generateAdapter = true)
data class EpisodeCrewCredit(
    val id: Int,
    val name: String,
    val jobs: List<String> = emptyList(),
    @Json(name = "profile_path") val profilePath: String? = null
)

/**
 * Panel-side widened episode crew. Same defensive rules as
 * [normalizedEpisodeCrew] (malformed rows dropped, siblings kept, jobs merged
 * per person) but keeps the jobs the panel's crew band adds. Kept separate so
 * [normalizedEpisodeCrew]'s contract for its other readers is unchanged.
 */
fun TmdbEpisode.normalizedEpisodePanelCrew(): List<EpisodeCrewCredit> =
    normalizePanelCrew(
        raw = crew.orEmpty().map { member ->
            Triple(member.id, member.name, member.profilePath) to member.job
        }
    )

private fun normalizePanelCrew(
    raw: List<Pair<Triple<Int?, String?, String?>?, String?>>
): List<EpisodeCrewCredit> {
    data class Accum(
        var name: String,
        var profilePath: String?,
        var firstIndex: Int,
        val jobs: MutableSet<String>
    )
    val people = LinkedHashMap<Int, Accum>()
    raw.forEachIndexed { index, (person, jobRaw) ->
        val job = jobRaw?.trim() ?: return@forEachIndexed
        val canonical = canonicalCrewJob(job)
            ?.takeIf { it in CANONICAL_CREW_JOB_ORDER }
            ?: return@forEachIndexed
        val (id, nameRaw, pathRaw) = person ?: return@forEachIndexed
        val personId = id ?: return@forEachIndexed
        val name = nameRaw?.trim()?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
        val path = pathRaw?.trim()?.takeIf { it.isNotBlank() }
        val existing = people[personId]
        if (existing == null) {
            people[personId] = Accum(name, path, index, mutableSetOf(canonical))
        } else {
            existing.jobs.add(canonical)
            if (existing.profilePath == null && path != null) existing.profilePath = path
        }
    }
    return people.entries
        .sortedWith(
            compareBy(
                { (_, value) ->
                    CANONICAL_CREW_JOB_ORDER.indexOfFirst { it in value.jobs }
                        .takeIf { it >= 0 } ?: Int.MAX_VALUE
                },
                { (_, value) -> value.firstIndex }
            )
        )
        .map { (personId, value) ->
            EpisodeCrewCredit(
                id = personId,
                name = value.name,
                jobs = CANONICAL_CREW_JOB_ORDER.filter { it in value.jobs },
                profilePath = value.profilePath
            )
        }
}

/** Valid TMDB guest stars in payload order; malformed rows are dropped, siblings kept. */
fun TmdbEpisode.normalizedEpisodeGuestStars(): List<TmdbCastMember> =
    guestStars.orEmpty().mapNotNull { star ->
        val id = star.id ?: return@mapNotNull null
        val name = star.name?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        TmdbCastMember(
            id = id,
            name = name,
            character = star.character?.trim()?.takeIf { it.isNotBlank() },
            profilePath = star.profilePath?.trim()?.takeIf { it.isNotBlank() },
            order = star.order
        )
    }

/**
 * Valid Director/Writer crew credits, one row per person, jobs merged and
 * ordered Director first then Writer. A person who did both appears once.
 * Order is directors (in payload order), then writer-only credits (in payload
 * order).
 */
fun TmdbEpisode.normalizedEpisodeCrew(): List<EpisodeCrewCredit> {
    data class Accum(
        var name: String,
        var profilePath: String?,
        var firstIndex: Int,
        val jobs: MutableSet<String>
    )

    val people = LinkedHashMap<Int, Accum>()
    crew.orEmpty().forEachIndexed { index, member ->
        val job = canonicalCrewJob(member.job)
            ?.takeIf { it in ACTOR_CREW_JOB_ORDER }
            ?: return@forEachIndexed
        val id = member.id ?: return@forEachIndexed
        val name = member.name?.trim()?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
        val path = member.profilePath?.trim()?.takeIf { it.isNotBlank() }
        val existing = people[id]
        if (existing == null) {
            people[id] = Accum(name, path, index, mutableSetOf(job))
        } else {
            existing.jobs.add(job)
            if (existing.profilePath == null && path != null) existing.profilePath = path
        }
    }
    return people.entries
        .sortedWith(
            compareBy(
                { (_, value) -> if ("Director" in value.jobs) 0 else 1 },
                { (_, value) -> value.firstIndex }
            )
        )
        .map { (id, value) ->
            EpisodeCrewCredit(
                id = id,
                name = value.name,
                jobs = ACTOR_CREW_JOB_ORDER.filter { it in value.jobs },
                profilePath = value.profilePath
            )
        }
}

@JsonClass(generateAdapter = true)
data class TmdbSeasonDetail(
    val episodes: List<TmdbEpisode> = emptyList(),
    /**
     * TMDB's primary season poster path, kept parsed for model stability and
     * other readers. Season posters no longer read this field: they ask
     * `GET tv/{id}/season/{n}/images`, filter to allowed languages, and rank
     * the list (see `TmdbRepository.seasonPosterAnswer`). The show's poster is
     * never substituted for a season.
     */
    @Json(name = "poster_path") val posterPath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCollectionRef(
    val id: Int,
    val name: String,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCollectionPart(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    // Collection parts are always movies; TMDB sends vote_average here too,
    // parsed so the collection rail can caption ratings.
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "original_language") val originalLanguage: String? = null
)

/**
 * A collection part as the identity the kids ceiling is checked under: the same
 * `tmdb:<id>` / "movie" spelling the search paths use (see
 * KidsSearchFilter.tmdbSearchMetas), so a rating lookup fetches THIS title.
 * Parts are always movies, so the type is fixed rather than taken from the
 * wire.
 */
internal fun TmdbCollectionPart.toMetaPreview(): MetaPreview = MetaPreview(
    id = "tmdb:$id",
    type = "movie",
    name = (title ?: name).orEmpty().trim()
)

@JsonClass(generateAdapter = true)
data class TmdbCollectionDetail(
    val id: Int,
    val name: String,
    val overview: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    val parts: List<TmdbCollectionPart> = emptyList()
)

// Search screen support

@JsonClass(generateAdapter = true)
data class TmdbKnownForItem(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "media_type") val mediaType: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbSearchPersonResult(
    val id: Int,
    val name: String,
    @Json(name = "profile_path") val profilePath: String? = null,
    @Json(name = "known_for_department") val knownForDepartment: String? = null,
    @Json(name = "known_for") val knownFor: List<TmdbKnownForItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbSearchPersonResponse(
    val page: Int = 1,
    val results: List<TmdbSearchPersonResult> = emptyList(),
    @Json(name = "total_pages") val totalPages: Int = 1
)

@JsonClass(generateAdapter = true)
data class TmdbSearchStudioResult(
    val id: Int,
    val name: String,
    @Json(name = "logo_path") val logoPath: String? = null,
    @Json(name = "origin_country") val originCountry: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbSearchCompanyResponse(
    val page: Int = 1,
    val results: List<TmdbSearchStudioResult> = emptyList(),
    @Json(name = "total_pages") val totalPages: Int = 1
)

@JsonClass(generateAdapter = true)
data class TmdbSearchCollectionResult(
    val id: Int,
    val name: String,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "original_language") val originalLanguage: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbSearchKeywordResult(
    val id: Int,
    val name: String
)

@JsonClass(generateAdapter = true)
data class TmdbSearchKeywordResponse(
    val page: Int = 1,
    val results: List<TmdbSearchKeywordResult> = emptyList(),
    @Json(name = "total_results") val totalResults: Int = 0,
    @Json(name = "total_pages") val totalPages: Int = 1
)

@JsonClass(generateAdapter = true)
data class TmdbSearchCollectionResponse(
    val page: Int = 1,
    val results: List<TmdbSearchCollectionResult> = emptyList(),
    @Json(name = "total_pages") val totalPages: Int = 1
)

@JsonClass(generateAdapter = true)
data class TmdbSearchTitleResult(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "popularity") val popularity: Double? = null,
    @Json(name = "vote_count") val voteCount: Int? = null,
    @Json(name = "original_title") val originalTitle: String? = null,
    @Json(name = "original_name") val originalName: String? = null,
    @Json(name = "media_type") val mediaType: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbSearchTitleResponse(
    val page: Int = 1,
    val results: List<TmdbSearchTitleResult> = emptyList(),
    // The two fields that make a result set finite rather than "whatever fit
    // in the first page". Modelled exactly like
    // [TmdbSearchKeywordResponse]'s totalResults; both are absent from a
    // failed/unknown body, and 0 then means "no total to show".
    @Json(name = "total_results") val totalResults: Int = 0,
    @Json(name = "total_pages") val totalPages: Int = 0
)

@JsonClass(generateAdapter = true)
data class TmdbGenreListResponse(
    val genres: List<TmdbGenre> = emptyList()
)

fun TmdbCredits?.director(): TmdbCrewMember? =
    this?.crew?.firstOrNull { canonicalCrewJob(it.job) == "Director" }

fun TmdbCredits?.writers(): List<TmdbCrewMember> =
    this?.crew?.filter { isWriterFamilyJob(it.job) } ?: emptyList()

fun TmdbDetail.releaseYear(): String? =
    bestReleaseDate()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }

fun TmdbDetail.bestReleaseDate(): String? {
    val rawDate = releaseDates?.results
        ?.firstOrNull { it.iso31661 == "US" }
        ?.releaseDates
        ?.firstOrNull { !it.releaseDate.isNullOrBlank() }
        ?.releaseDate
        ?: releaseDates?.results
            ?.asSequence()
            ?.flatMap { it.releaseDates.asSequence() }
            ?.firstOrNull { !it.releaseDate.isNullOrBlank() }
            ?.releaseDate
        ?: releaseDate
        ?: firstAirDate

    return rawDate?.substringBefore("T")?.takeIf { it.isNotBlank() }
}

/**
 * The US certification alone - the kids GATE's read, deliberately without
 * [certification]'s foreign fallback (spec 2026-11-30).
 *
 * The gate decides a CEILING, and a foreign rating must not decide a US
 * question. The field case: South Park's Detail on a strict PG kids profile
 * showed `TV-Y`, which ranks 0 and sails under the ceiling, while every
 * real-world source says TV-MA. Whether that string came from TMDB's US entry
 * or from the first foreign one, the gate has no business resting the answer on
 * a country the viewer is not in - so a title whose US entry does not say is
 * "unknown" to the gate.
 *
 * Unknown is not "allowed": `KidsMode.allowed` already owns that rule (dropped
 * on a strict ceiling, kept only on the loosest one).
 *
 * Display keeps [certification], foreign fallback included: the Detail meta row
 * may show a title's foreign rating where the gate must not weigh it. The two
 * diverge on purpose, the same way the release-date decisions are US-first
 * (2026-11-28) - this is the one decision that rule never reached.
 *
 * A US entry that exists but carries a blank rating is "no US answer", NOT a
 * reason to fall through to another country's rating.
 */
fun TmdbDetail.certificationUsOnly(
    isMovie: Boolean,
    region: String = "US"
): String? =
    if (isMovie) {
        val country = region.trim().uppercase()
        releaseDates?.results
            ?.firstOrNull { it.iso31661.equals(country, ignoreCase = true) }
            ?.releaseDates
            ?.firstOrNull { !it.certification.isNullOrBlank() }
            ?.certification
            ?.takeIf { it.isNotBlank() }
    } else {
        val country = region.trim().uppercase()
        contentRatings?.results
            ?.firstOrNull { it.iso31661.equals(country, ignoreCase = true) }
            ?.rating
            ?.takeIf { it.isNotBlank() }
    }

fun TmdbDetail.certification(
    isMovie: Boolean,
    region: String = "US"
): String? {
    val country = region.trim().uppercase()
    return if (isMovie) {
        releaseDates?.results
            ?.firstOrNull { it.iso31661.equals(country, ignoreCase = true) }
            ?.releaseDates
            ?.firstOrNull { !it.certification.isNullOrBlank() }
            ?.certification
            ?.takeIf { it.isNotBlank() }
            ?: releaseDates?.results
                ?.asSequence()
                ?.flatMap { it.releaseDates.asSequence() }
                ?.mapNotNull { it.certification?.takeIf(String::isNotBlank) }
                ?.firstOrNull()
    } else {
        contentRatings?.results
            ?.firstOrNull { it.iso31661.equals(country, ignoreCase = true) }
            ?.rating
            ?.takeIf { it.isNotBlank() }
            ?: contentRatings?.results
                ?.asSequence()
                ?.mapNotNull { it.rating?.takeIf(String::isNotBlank) }
                ?.firstOrNull()
    }
}

/**
 * The release dates the two at-home decisions are allowed to see.
 *
 * US-FIRST, and television entries removed (spec 2026-11-28, F1/F2). Both
 * [movieStatusTag] and [isAvailableAtHome] used to flatten EVERY country in the
 * payload, which let a foreign date decide a US question in either direction: a
 * scheduled JP television airing (TMDB type 6) made a title read "On Digital"
 * and kept it on rails the filter exists to hide, while a foreign theatrical or
 * future date could veto a title that was already out on US VOD. The two
 * siblings beside this helper - [bestReleaseDate] and [certification] - have
 * always scoped US-first; this is that rule, and the only copy of it.
 *
 * Type 6 is dropped HERE rather than at each check, so no check can count it
 * again. TMDB defines 6 as a television broadcast premiere ("only enter the
 * first airing per country"), which is not a VOD or disc release and says
 * nothing about whether the title is watchable at home - a future airing in
 * another country is the shape that used to read as "On Digital Today".
 * The catalog builder already models Digital as type 4 only for the same
 * reason (see CatalogBuilderModels).
 *
 * Fallback rule, pinned: a payload that carries a US block is decided from the
 * US block ALONE, even when that block lists no digital or physical entry and
 * another country does - the US block is TMDB saying "this is where it opened",
 * and answering from Berlin when the payload has the US answer is the bug.
 * A payload with NO US block at all falls back to every country: that is the
 * data-gap tail, where the previous behaviour is kept rather than inventing a
 * "not available" out of missing data.
 */
private fun TmdbDetail.scopedReleaseDates(): List<MovieReleaseDateRef> {
    val countries = releaseDates?.results.orEmpty()
    // The same test [bestReleaseDate] uses for its US block.
    val scoped = countries.filter { it.iso31661 == "US" }.ifEmpty { countries }
    return scoped.flatMap { country ->
        country.releaseDates.mapNotNull { entry ->
            if (entry.type == RELEASE_TYPE_TV) return@mapNotNull null
            parseReleaseDate(entry.releaseDate)?.let { date ->
                MovieReleaseDateRef(type = entry.type, date = date)
            }
        }
    }
}

/**
 * TMDB release type 6: a television broadcast premiere. Not a home release.
 *
 * TMDB's own guide for it is "only enter the first airing per country", which
 * is a schedule, not availability - a title can be scheduled on TV in one
 * country and be nowhere on demand at home. It is deliberately absent from both
 * decision functions (spec 2026-11-28, F2); [scopedReleaseDates] removes it
 * before either of them looks at a date.
 */
private const val RELEASE_TYPE_TV = 6

/**
 * Batch H: the public digital-release helpers over the one US-first scoped
 * date list. Type 4 is TMDB's digital release; foreign dates and type 6
 * television airings never qualify.
 */
fun TmdbDetail.digitalReleaseDates(): List<LocalDate> =
    scopedReleaseDates()
        .filter { it.type == 4 }
        .map { it.date }
        .sorted()

/** Earliest digital release on or after [today], or null when none is known. */
fun TmdbDetail.nextDigitalReleaseDate(
    today: LocalDate = LocalDate.now()
): LocalDate? =
    digitalReleaseDates().firstOrNull { !it.isBefore(today) }

/** Most recent digital release on or before [today], or null. */
fun TmdbDetail.latestDigitalReleaseDate(
    today: LocalDate = LocalDate.now()
): LocalDate? =
    digitalReleaseDates().lastOrNull { !it.isAfter(today) }

// How long a wide run still counts as "In Theaters" after the theatrical
// release date (wide runs typically span 4-8 weeks before PVOD/VOOD).
private const val MOVIE_THEATRICAL_WINDOW_DAYS =
    45L

// Premium-VOD windows are short (PVOD typically lands 17-45 days after the
// theatrical date), so the digital date frequently arrives while the
// theatrical window is still open -- the digital tag must win.
private const val MOVIE_DIGITAL_FRESH_WINDOW_DAYS =
    21L

/**
 * User-facing movie tag derived from TMDB data. TMDB's movie status is
 * just the production lifecycle (Released / In Production / ...), which
 * says nothing about where the movie is watchable - so once a movie is
 * released, the tag is derived from the appended release_dates payload
 * instead:
 *
 *  - digital release (type 4) today -> On Digital Today
 *  - digital release within the last ~3 weeks -> On Digital
 *  - an older digital release -> Streaming
 *  - a physical release (type 5) that has already happened, with no
 *    digital release at all -> On Physical
 *  - theatrical release (type 2/3) within the last ~45 days -> In Theaters
 *  - an upcoming theatrical date -> Coming Soon
 *  - otherwise plain Released (or the lifecycle status when it is not
 *    released yet: In Production / Post Production / Planned / Canceled /
 *    Rumored)
 *
 * Priority rule: any past home availability (digital or physical) outranks
 * theatrical recency -- the tag answers "where can I watch this now", so a
 * title on VOD or disc is never "In Theaters" even when its theatrical
 * date still sits inside the window. That covers PVOD titles (Moana live-
 * action style: digital date lands mid-theatrical-run) and titles that
 * went theatrical-straight-to-disc with no digital date listed at all.
 *
 * SCOPED US-FIRST (spec 2026-11-28, F1/F2): every date below comes from
 * [scopedReleaseDates], so a foreign theatrical, digital or television
 * premiere cannot decide the tag when the payload has a US block. Television
 * (type 6) is not in the home set at all - see [RELEASE_TYPE_TV].
 */
fun TmdbDetail.movieStatusTag(): String? {

    val normalizedStatus =
        status?.trim().orEmpty()

    when (normalizedStatus.lowercase()) {
        "in production" -> return "In Production"
        "post production" -> return "Post Production"
        "planned" -> return "Planned"
        "canceled", "cancelled" -> return "Canceled"
        "rumored" -> return "Rumored"
    }

    val parsedDates = scopedReleaseDates()

    val theatricalDates =
        parsedDates
            .filter { it.type == 2 || it.type == 3 }
            .map { it.date }

    val homeReleaseDates =
        parsedDates
            .filter { it.type == 4 }
            .map { it.date }

    val physicalDates =
        parsedDates
            .filter { it.type == 5 }
            .map { it.date }

    val today =
        LocalDate.now()

    // Home availability beats the theatrical tag: the tag answers "where
    // can I watch this now", so a title with any home release is never
    // "In Theaters" regardless of its theatrical date. "...Today" is
    // strictly the day the digital date lands; afterwards it decays
    // through the fresh window to plain "Streaming".
    if (homeReleaseDates.any { it == today }) {
        return "On Digital Today"
    }

    val digitalFresh = homeReleaseDates.any { date ->
        !date.isAfter(today) && date >= today.minusDays(MOVIE_DIGITAL_FRESH_WINDOW_DAYS)
    }
    if (digitalFresh) {
        return "On Digital"
    }

    if (homeReleaseDates.any { date -> !date.isAfter(today) }) {
        return "Streaming"
    }

    // Titles TMDB lists no digital (type 4) date for may still be on
    // disc (type 5 = Physical) -- including ones that went theatrical-
    // straight-to-disc while the theatrical window was nominally open.
    // Only reached when no digital release exists at all.
    if (physicalDates.any { date -> !date.isAfter(today) }) {
        return "On Physical"
    }

    // No home release listed anywhere: fall back to theatrical recency.
    if (
        theatricalDates.any { date ->
            !date.isAfter(today) &&
                date >= today.minusDays(MOVIE_THEATRICAL_WINDOW_DAYS)
        }
    ) {
        return "In Theaters"
    }

    if (theatricalDates.any { it.isAfter(today) }) {
        return "Coming Soon"
    }

    val primaryDate =
        bestReleaseDate()
            ?.let(::parseReleaseDate)

    return when {
        primaryDate != null &&
            primaryDate.isAfter(today) ->
            "Coming Soon"

        primaryDate != null ->
            "Released"

        normalizedStatus.equals(
            "Released",
            ignoreCase = true
        ) ->
            "Released"

        else -> null
    }
}

/**
 * Tri-state at-home availability for the Home digital-release filter:
 *  - true  -> a digital (type 4) or physical (type 5) release has
 *             already happened — watchable somewhere at home
 *  - false -> positively NOT available at home yet: sitting inside the
 *             theatrical window with no home date, has only future
 *             release dates, or carries an unreleased lifecycle status
 *             (In Production / Post Production / Planned / Rumored)
 *  - null  -> unknown (no release-dates payload and no status); callers
 *             keep the title when unknown — the filter only hides what
 *             it can positively tell.
 *
 * SCOPED US-FIRST (spec 2026-11-28, F1/F2): a payload with a US block is
 * decided from that block alone, so a foreign date can neither mark a title
 * available (a JP television airing used to) nor hide one (a foreign theatrical
 * or future date used to). Television (type 6) is never availability — see
 * [RELEASE_TYPE_TV]. A payload with no US block falls back to every country,
 * the data-gap tail, and type 6 is excluded there too.
 */
fun TmdbDetail.isAvailableAtHome(today: LocalDate = LocalDate.now()): Boolean? {

    val parsedDates = scopedReleaseDates()

    val digitalPast =
        parsedDates.any {
            it.type == 4 && !it.date.isAfter(today)
        }

    val physicalPast =
        parsedDates.any { it.type == 5 && !it.date.isAfter(today) }

    if (digitalPast || physicalPast) {
        return true
    }

    when (status?.trim()?.lowercase()) {
        "in production", "post production", "planned", "rumored" -> return false
    }

    val theatricalRecent =
        parsedDates.any {
            (it.type == 2 || it.type == 3) &&
                !it.date.isAfter(today) &&
                it.date >= today.minusDays(MOVIE_THEATRICAL_WINDOW_DAYS)
        }

    if (theatricalRecent) {
        return false
    }

    if (parsedDates.any { it.date.isAfter(today) }) {
        return false
    }

    // Old theatrical title with no digital/physical record (a data gap,
    // assume it surfaced on VOD long ago) or a title with no release
    // info at all — not enough signal to hide.
    return if (parsedDates.isEmpty() && status.isNullOrBlank()) null else true
}

/**
 * Tri-state "has this series started airing yet?" for the Hide Unreleased
 * Titles switch (2026-12-07, Kenny's billboard report).
 *
 * The switch used to exempt every non-movie before any lookup
 * (`filterByHomeAvailability`'s first branch), which was written for RETURNING
 * shows - a series is episodically available once it has started - and it also
 * covered a series whose first episode has never aired. The billboard then dealt
 * the Harry Potter series onto the hero six weeks before its premiere.
 *
 * Deliberately NOT folded into [isAvailableAtHome]: that verdict is about a home
 * RELEASE (digital/physical, US-first scoping, type-6 exclusion) and a series
 * has no such event. This one asks the only question a series can answer - has
 * an episode aired - and the two rules must be able to move independently.
 *
 *  - true  -> the show has started: an episode is dated today or earlier, or
 *             [firstAirDate] is. An AIRED episode wins over a contradicting
 *             first-air field (TMDB's season-1 dates drift; a last episode does
 *             not appear for a show that never aired).
 *  - false -> positively not started: [firstAirDate] parses to a day after
 *             [today], and nothing has aired.
 *  - null  -> unknown: no parseable date. The caller KEEPS the title, exactly as
 *             the movie verdict does - the filter only hides what it can prove.
 *
 * `status` is never consulted. "Planned" / "In Production" lag, and a returning
 * show is "Returning Series" while it airs; the dated first episode is the
 * evidence the field report asked for. [nextEpisodeToAir] is never consulted
 * either: a returning show's next season is in the future and that is not a
 * reason to hide it.
 */
fun TmdbDetail.isSeriesReleased(today: LocalDate = LocalDate.now()): Boolean? {

    val aired = parseReleaseDate(lastEpisodeToAir?.airDate)

    if (aired != null && !aired.isAfter(today)) {
        return true
    }

    val firstAired = parseReleaseDate(firstAirDate)

    if (firstAired != null) {
        return !firstAired.isAfter(today)
    }

    return null
}

/**
 * Whether [this] cast/crew credit proves, from its own date, that it has not
 * come out yet (2026-12-07, Hide Unreleased Titles for series too).
 *
 * A credit carries the date its surface would need and nothing else, so this is
 * a positive-future test only: no detail fetch, no release-window reasoning (a
 * movie that is out in theaters stays, as the actor page has always decided).
 * A series credit reads [firstAirDate], a movie credit [releaseDate], and a
 * credit with no known media type or no parseable date is KEPT - the same
 * "only hide what it can prove" rule as every other availability answer.
 */
fun TmdbPersonCredit.isUnairedCredit(today: LocalDate = LocalDate.now()): Boolean {

    val date = when (mediaType?.trim()?.lowercase()) {
        "movie" -> parseReleaseDate(releaseDate)
        "tv", "series", "show" -> parseReleaseDate(firstAirDate)
        else -> null
    } ?: return false

    return date.isAfter(today)
}

private data class MovieReleaseDateRef(
    val type: Int?,
    val date: LocalDate
)

private fun parseReleaseDate(raw: String?): LocalDate? {

    val trimmed =
        raw
            ?.substringBefore("T")
            ?.trim()
            .orEmpty()

    if (trimmed.isBlank()) {
        return null
    }

    return runCatching {
        LocalDate.parse(trimmed)
    }.getOrNull()
}

/** Where a TMDB clearlogo came from: an explicit English mark or an untagged one. */
enum class TmdbLogoPickSource { EN, NEUTRAL }

/** The winning TMDB clearlogo and its language class. */
internal data class TmdbLogoPick(
    val path: String,
    val source: TmdbLogoPickSource
)

/**
 * Picks a TMDB wordmark without ever choosing foreign-language art.
 *
 * English wins first; TMDB's `null` (unset language) is the only fallback, so
 * titles with only an untagged neutral mark keep a clearlogo. Foreign-tagged
 * logos are excluded entirely. Within one language class, votes and then width
 * break ties.
 */
internal fun pickBestTmdbLogo(
    logos: List<TmdbImageAsset>,
    appLanguage: String? = null
): TmdbLogoPick? {
    // Scope the untagged (NEUTRAL) fallback to the app language: explicit
    // English must not draw an untagged wordmark (often the original-language
    // mark); Auto and non-English app languages keep the neutral fallback.
    val explicitLanguage = appLanguage
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { Locale.forLanguageTag(it).language.lowercase(Locale.ROOT) }
    val allowNeutral = explicitLanguage != "en"
    return logos.asSequence()
        .filter { !it.filePath.isNullOrBlank() }
        .mapNotNull { asset ->
            val language = asset.iso6391?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val source = when {
                language == "en" -> TmdbLogoPickSource.EN
                language.isEmpty() -> if (allowNeutral) TmdbLogoPickSource.NEUTRAL else null
                else -> null
            }
            source?.let { Triple(asset, it, it.ordinal) }
        }
        .sortedWith(
            compareBy<Triple<TmdbImageAsset, TmdbLogoPickSource, Int>> { it.third }
                .thenByDescending { it.first.voteAverage ?: 0.0 }
                .thenByDescending { it.first.width ?: 0 }
        )
        .mapNotNull { (asset, source, _) ->
            asset.filePath?.takeIf(String::isNotBlank)?.let { TmdbLogoPick(it, source) }
        }
        .firstOrNull()
}

/**
 * The title's best allowed wordmark, or null when TMDB has none.
 *
 * English first, then an untagged (`null` language) mark, and never a foreign
 * one. The language class is carried by [pickBestTmdbLogo] for callers that
 * report provenance; every caller already falls back (add-on/item logo, then
 * the plain title), so nothing goes blank.
 */
fun TmdbDetail.bestLogoPath(): String? =
    pickBestTmdbLogo(
        images?.logos.orEmpty(),
        appLanguage = TmdbLanguage.explicitAppLanguage()
    )?.path

/**
 * The best season poster path from a TMDB season images list, or null when no
 * allowed image exists.
 *
 * Never foreign: allowed art is the profile language, then English, then
 * textless (null language), ranked by votes and then width. A non-English
 * [preferredLanguage] adds its language ahead of English; blank/null/English
 * keeps the English-only set.
 */
internal fun bestSeasonPosterPath(
    posters: List<TmdbImageAsset>,
    preferredLanguage: String? = null
): String? {
    val preferred = preferredLanguage
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { Locale.forLanguageTag(it).language.lowercase(Locale.ROOT) }
        ?.takeIf { it.isNotEmpty() && it != "en" }
    return posters
        .asSequence()
        .filter { !it.filePath.isNullOrBlank() }
        .mapNotNull { asset ->
            val language = asset.iso6391
                ?.trim()
                ?.lowercase(Locale.ROOT)
                .orEmpty()
                .substringBefore('-')
            val rank = when {
                language.isEmpty() -> 2
                preferred != null && language == preferred -> 0
                language == "en" -> 1
                else -> null
            }
            rank?.let { asset to it }
        }
        .sortedWith(
            compareBy<Pair<TmdbImageAsset, Int>> { it.second }
                .thenByDescending { it.first.voteAverage ?: 0.0 }
                .thenByDescending { it.first.width ?: 0 }
        )
        .mapNotNull { it.first.filePath?.takeIf(String::isNotBlank) }
        .firstOrNull()
}

/**
 * Backdrop for rail/landscape cards: the best text-free (or English)
 * images.backdrops entry that differs from the primary backdropPath, falling
 * back to the primary when the title has no other usable backdrop. Keeps cards
 * visually distinct from the Home hero, which always shows the primary
 * backdrop, without pulling in the foreign-language art TMDB also lists.
 */
fun TmdbDetail.cardBackdropPath(): String? =
    bestCardBackdropPath(
        backdrops = images?.backdrops.orEmpty(),
        primaryPath = backdropPath
    )

/**
 * The one rule a card's backdrop is chosen by, over whatever image list the
 * caller holds: text-free (no language set) first, then English, then vote
 * average - and never [primaryPath], so a card does not repeat the image the
 * surface it was opened from is already showing.
 *
 * Shared, because a TMDB COLLECTION's images do not arrive on a detail
 * response: `/collection/{id}/images` has to be asked for on its own (see
 * [TmdbApiService.getCollectionImages]), and a second copy of this order is
 * exactly how a collection tile would end up ranked differently from every
 * other card in the app. [cardBackdropPath] is the title-shaped entry point to
 * it; the collection-shaped one is
 * [TmdbRepository.fetchCollectionBackdropCached].
 *
 * [primaryPath] is a TMDB `file_path` (`/abc.jpg`), never a URL: the image
 * paths it is compared against are the API's own.
 */
/**
 * The backdrop pick plus the house-style verdict: whether it is CLEAN art
 * (textless/null-language TMDB artwork that can carry a corner clearlogo) or
 * baked/English artwork (whose corner must be suppressed).
 */
internal data class CardBackdropChoice(
    val path: String?,
    val clean: Boolean
)

internal fun bestCardBackdropChoice(
    backdrops: List<TmdbImageAsset>,
    primaryPath: String?,
    cleanPrimaryFirst: Boolean = true
): CardBackdropChoice {
    val primary = primaryPath?.takeIf { it.isNotBlank() }
    val usable = backdrops.filter { !it.filePath.isNullOrBlank() }
    if (!cleanPrimaryFirst) {
        // Legacy order for the pinned Top 10 rails (fence): textless/English
        // alternates first, then the primary fallback, unchanged from before
        // the house-style rule.
        val legacy = usable
            .sortedWith(
                compareBy<TmdbImageAsset> { if (it.iso6391 == null) 0 else if (it.iso6391 == "en") 1 else 2 }
                    .thenByDescending { it.voteAverage ?: 0.0 }
            )
            .mapNotNull { it.filePath?.takeIf(String::isNotBlank) }
            .firstOrNull { it != primary }
            ?: primary
        return CardBackdropChoice(legacy, clean = false)
    }

    fun pathOf(asset: TmdbImageAsset): String? = asset.filePath?.takeIf(String::isNotBlank)
    val cleanRanked = usable
        .filter { it.iso6391.isNullOrBlank() }
        .sortedWith(compareByDescending<TmdbImageAsset> { it.voteAverage ?: 0.0 })
        .mapNotNull(::pathOf)
    val cleanWinner = cleanRanked.firstOrNull { it != primary }
        ?: cleanRanked.firstOrNull { it == primary }
    if (cleanWinner != null) {
        return CardBackdropChoice(cleanWinner, clean = true)
    }

    // No clean TMDB backdrop: English is the only allowed non-clean fallback.
    // Foreign-language art is never chosen; with nothing else, the primary
    // remains the last resort as it always was.
    val englishRanked = usable
        .filter { it.iso6391.equals("en", ignoreCase = true) }
        .sortedWith(compareByDescending<TmdbImageAsset> { it.voteAverage ?: 0.0 })
        .mapNotNull(::pathOf)
    val englishWinner = englishRanked.firstOrNull { it != primary }
        ?: englishRanked.firstOrNull { it == primary }
    return CardBackdropChoice(englishWinner ?: primary, clean = false)
}

internal fun bestCardBackdropPath(
    backdrops: List<TmdbImageAsset>,
    primaryPath: String?
): String? = bestCardBackdropChoice(backdrops, primaryPath).path

/** The legacy ranking, kept only for the fenced Top 10 rails. */
internal fun bestCardBackdropPathLegacy(
    backdrops: List<TmdbImageAsset>,
    primaryPath: String?
): String? = bestCardBackdropChoice(backdrops, primaryPath, cleanPrimaryFirst = false).path

/**
 * Poster for the Home hero's fallback (titles with no backdrop): the first
 * images.posters entry that differs from the primary posterPath, falling
 * back to the primary when only one exists. Prevents the hero from
 * displaying the exact poster the focused rail card shows.
 */
fun TmdbDetail.alternatePosterPath(): String? {

    val primary = posterPath?.takeIf { it.isNotBlank() }

    return images?.posters
        ?.asSequence()
        ?.mapNotNull { it.filePath?.takeIf(String::isNotBlank) }
        ?.firstOrNull { it != primary }
        ?: primary
}

/**
 * A TMDB image at an explicit ladder rung ([size] such as `w185`, `w342`,
 * `w500`, `w780`).
 *
 * The rungs are fixed by TMDB, so a caller that knows its render size should
 * name it instead of taking `original`: decoding a multi-megapixel poster into
 * an 88dp avatar is pure waste on a 1.7 GB TV box, and Coil holds the decoded
 * bitmap in the memory cache alongside every other tile on screen.
 */
fun tmdbImage(path: String?, size: String): String? =
    path?.takeIf { it.isNotBlank() }
        ?.let { "https://image.tmdb.org/t/p/$size$it" }

/** The full-size original; use [tmdbImage] whenever the render size is known. */
fun tmdbImageOriginal(path: String?): String? = tmdbImage(path, "original")

fun TmdbDetail.displayRuntimeMinutes(): Int? =
    runtime?.takeIf { it > 0 }
        ?: episodeRunTime.firstOrNull { it > 0 }

fun TmdbDetail.displayRuntime(): String? =
    displayRuntimeMinutes()?.let { "$it min" }

fun TmdbDetail.displayRating(): String? =
    voteAverage
        ?.takeIf { it > 0.0 }
        ?.let { "%.1f".format(Locale.US, it) }

fun TmdbDetail.displayDescription(): String? =
    overview?.trim()?.takeIf { it.isNotEmpty() }

/** Genre names as TMDB spells them, capped, or null when there are none. */
fun TmdbDetail.displayGenres(limit: Int = 3): String? =
    genres
        .asSequence()
        .map { it.name.trim() }
        .filter(String::isNotEmpty)
        .take(limit)
        .joinToString(", ")
        .takeIf { it.isNotEmpty() }

/**
 * How long the thing is, in the form each type actually has it. A movie has a
 * single runtime; a series has a commitment (seasons, episodes) and a
 * per-episode runtime, which is the difference between "an evening" and "the
 * next three months".
 */
fun TmdbDetail.displayLengthLabel(isMovie: Boolean): String? =
    if (isMovie) {
        displayRuntime()
    } else {
        buildList {
            numberOfSeasons?.takeIf { it > 0 }?.let {
                add(if (it == 1) "1 season" else "$it seasons")
            }
            numberOfEpisodes?.takeIf { it > 0 }?.let { add("$it eps") }
            displayRuntime()?.let(::add)
        }.joinToString(" • ").takeIf { it.isNotEmpty() }
    }

/**
 * The one-line "everything you want before pressing play" summary: the same
 * certification / year / length the detail screen's meta row shows, plus genre
 * and audience rating. For surfaces with room for a single line, such as the
 * player's because-you-watched featured strip.
 */
fun TmdbDetail.displayMetaLine(
    isMovie: Boolean,
    /**
     * How many genres to name. The player's credits strip has a single line and
     * these are the only genres in the app shown on one, so it asks for one -
     * the first genre is the one that describes the title, while three read as
     * a tag cloud on a strip this small.
     */
    genreLimit: Int = 3
): String? =
    listOfNotNull(
        certification(isMovie),
        releaseYear(),
        displayLengthLabel(isMovie),
        displayGenres(limit = genreLimit),
        displayRating()?.let { "\u2605 $it" }
    ).joinToString(" • ").takeIf { it.isNotEmpty() }

/**
 * Single most useful length figure for a small card, where the full series
 * scope would not fit: seasons for a series, runtime for a movie.
 */
fun TmdbDetail.displayShortLength(isMovie: Boolean): String? =
    if (isMovie) {
        displayRuntime()
    } else {
        numberOfSeasons?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" }
            ?: displayRuntime()
    }

/** Compact "year • length" for recommendation cards. */
fun TmdbDetail.displayCardMeta(isMovie: Boolean): String? =
    listOfNotNull(releaseYear(), displayShortLength(isMovie))
        .joinToString(" • ")
        .takeIf { it.isNotEmpty() }

fun TmdbDetail.displayLanguage(): String? =
    originalLanguage
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.uppercase(Locale.US)

fun TmdbDetail.displayCountry(): String? =
    originCountries
        .asSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
        .joinToString(", ")
        .takeIf { it.isNotEmpty() }

        

        fun TmdbDetail.episodeCountForSeason(seasonNumber: Int): Int? =
    seasons
        .firstOrNull { it.seasonNumber == seasonNumber }
        ?.episodeCount
        ?.takeIf { it > 0 }

/**
 * The season's own name when the metadata carries one — American Horror
 * Story's "Coven", Monster's "The Jeffrey Dahmer Story". Null when TMDB only
 * repeats its generic auto-name ("Season 3", "Specials"), because a heading
 * gains nothing from that. Anthology shows are the reason this exists: for
 * them the season number is the one part of the season a viewer never uses.
 */
fun TmdbDetail.displaySeasonName(seasonNumber: Int): String? =
    seasons
        .firstOrNull { it.seasonNumber == seasonNumber }
        ?.name
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.isGenericSeasonName(seasonNumber) }

/** "Season 3" / "Specials" are TMDB placeholders, not a name the show chose. */
private fun String.isGenericSeasonName(seasonNumber: Int): Boolean {
    val normalized = lowercase(Locale.US).replace(Regex("\\s+"), " ")
    return normalized == "specials" || normalized == "season $seasonNumber"
}

       fun TmdbDetail.displaySeasonCount(): Int? =
    numberOfSeasons?.takeIf { it > 0 }

fun TmdbDetail.displayEpisodeCount(): Int? =
    numberOfEpisodes?.takeIf { it > 0 }

fun TmdbDetail.displaySeasonEpisodeCount(): String? {
    val seasonCount = displaySeasonCount()
    val episodeCount = displayEpisodeCount()

    return when {
        seasonCount != null && episodeCount != null ->
            "$seasonCount ${if (seasonCount == 1) "Season" else "Seasons"} • " +
                "$episodeCount ${if (episodeCount == 1) "Episode" else "Episodes"}"

        seasonCount != null ->
            "$seasonCount ${if (seasonCount == 1) "Season" else "Seasons"}"

        episodeCount != null ->
            "$episodeCount ${if (episodeCount == 1) "Episode" else "Episodes"}"

        else -> null
    }
}

private fun String.parsedLocalDate(): java.time.LocalDate? =
    takeIf { it.isNotBlank() }
        ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

fun TmdbPersonDetail.formattedBirthday(
    locale: Locale = AppLanguage.currentDisplayLocale()
): String? =
    birthday?.parsedLocalDate()
        ?.format(DateFormats.monthDayYear(locale))
        ?: birthday?.takeIf { it.isNotBlank() }

fun TmdbPersonDetail.formattedDeathday(
    locale: Locale = AppLanguage.currentDisplayLocale()
): String? =
    deathday?.parsedLocalDate()
        ?.format(DateFormats.monthDayYear(locale))
        ?: deathday?.takeIf { it.isNotBlank() }

fun TmdbPersonDetail.age(today: LocalDate = LocalDate.now()): Int? {
    val born = birthday?.parsedLocalDate() ?: return null
    val end = deathday?.parsedLocalDate() ?: today
    return java.time.Period.between(born, end).years
}

fun TmdbPersonDetail.metaLine(
    locale: Locale = AppLanguage.currentDisplayLocale(),
    today: LocalDate = LocalDate.now()
): String {
    val parts = mutableListOf<String>()

    knownForDepartment?.takeIf { it.isNotBlank() }?.let { parts += it }

    val born = birthday?.parsedLocalDate()
    if (born != null) {
        val died = deathday?.parsedLocalDate()
        val years = age(today) ?: 0
        parts += if (died != null) {
            PersonMetaText.lifetime(
                formattedBirthday(locale).orEmpty(),
                formattedDeathday(locale).orEmpty(),
                years,
                locale
            )
        } else {
            PersonMetaText.born(
                formattedBirthday(locale).orEmpty(),
                years,
                locale
            )
        }
    }

    placeOfBirth?.takeIf { it.isNotBlank() }?.let { parts += it }

    return parts.joinToString(" • ")
}
