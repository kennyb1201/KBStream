package com.kennyb1201.kbstream.data.tmdb

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The two detail projections' appended blocks.
 *
 * [FULL] is the Detail screen's payload. [SLIM] is what a rail card, badge,
 * next-episode walk or playback target actually reads: no credits, videos,
 * recommendations, reviews or keywords. `images`, `release_dates` and
 * `content_ratings` still have to be there - the card art helpers and the Kids
 * Mode ceiling read them through helpers rather than fields.
 */
internal object TmdbAppend {
    const val MOVIE_FULL =
        "release_dates,credits,videos,recommendations,reviews,keywords,images,awards,external_ids"
    const val MOVIE_SLIM = "release_dates,images"
    const val TV_FULL =
        "content_ratings,credits,videos,recommendations,reviews,keywords,images,awards,external_ids"
    const val TV_SLIM = "content_ratings,images"

    /** E4: the appends the hero reads (art, trailer, cast, certification). */
    const val MOVIE_HERO = "images,videos,credits,release_dates"
    const val TV_HERO = "images,videos,credits,content_ratings"

    /** B2: the appends a slim seed does not carry, requested on the full pass. */
    const val MOVIE_FULL_MINUS_SLIM =
        "credits,videos,recommendations,reviews,keywords,awards,external_ids"
    const val TV_FULL_MINUS_SLIM =
        "credits,videos,recommendations,reviews,keywords,awards,external_ids"
}

interface TmdbApiService {
    @GET("find/{externalId}")
    suspend fun find(
        @Path("externalId") externalId: String,
        @Query("api_key") apiKey: String,
        @Query("external_source") externalSource: String = "imdb_id"
    ): TmdbFindResponse

    /**
     * Detail with the appended `images` restricted to English and textless art.
     *
     * Leave `include_image_language` off and TMDB answers with every locale it
     * holds: a probe of five titles came back with logos in 13-21 languages and
     * backdrops in 8-13. `TmdbDetail.bestLogoPath()` and `cardBackdropPath()`
     * only *prefer* English over the rest, so a title with no English wordmark
     * was handed a foreign one - which is how foreign clearlogos and
     * title-burned-in backdrops reached the heroes and the cards. Filtering the
     * RESPONSE is what fixes every consumer at once, including the ones that
     * read `images.logos` directly, and it costs nothing: all eleven titles
     * probed (Western, anime, Turkish, Bollywood) kept their English art.
     *
     * English-first matches the rest of the app - Settings > Browse & discover
     * is English-only by default and the discover rails ask for
     * `with_original_language=en`. A title with neither an English nor a
     * textless image answers with an empty list, and every caller already has
     * its own fallback (addon art, the item's own image, then the plain title).
     */
    @GET("movie/{id}")
    suspend fun getMovie(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("append_to_response") append: String = TmdbAppend.MOVIE_FULL,
        @Query("include_image_language") imageLanguage: String = TmdbLanguage.imageLanguage(),
        // A1: the detail payload bundles review page 1, so it sends the
        // explicit review language profile on every call (en-US for English).
        @Query("language") language: String? = TmdbLanguage.reviewLanguage()
    ): TmdbDetail

    /** See [getMovie]: the appended `images` are language-restricted the same way. */
    @GET("tv/{id}")
    suspend fun getTv(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("append_to_response") append: String = TmdbAppend.TV_FULL,
        @Query("include_image_language") imageLanguage: String = TmdbLanguage.imageLanguage(),
        @Query("language") language: String? = TmdbLanguage.reviewLanguage()
    ): TmdbDetail

    /** Per-title watch providers (all countries; the repository trims to one region). */
    @GET("movie/{id}/watch/providers")
    suspend fun getMovieWatchProviders(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbWatchProvidersResponse

    @GET("tv/{id}/watch/providers")
    suspend fun getTvWatchProviders(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbWatchProvidersResponse

    @GET("movie/{id}/reviews")
    suspend fun getMovieReviews(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int,
        @Query("language") language: String? = TmdbLanguage.reviewLanguage()
    ): TmdbReviews

    @GET("tv/{id}/reviews")
    suspend fun getTvReviews(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int,
        @Query("language") language: String? = TmdbLanguage.reviewLanguage()
    ): TmdbReviews

    /**
     * A title's videos, and nothing else.
     *
     * The browse long-press menu knows a title's TMDB id but not its videos -
     * those only arrive appended to the Detail fetch above, which for a trailer
     * lookup would also pull credits, recommendations, reviews, keywords, images
     * and awards. One press, one light call: this is the endpoint pair that
     * makes "Play trailer" affordable from a poster menu.
     *
     * Same [TmdbVideos] shape the appended `videos` blob parses as, so
     * `TrailerPick.best` serves both without a second model.
     */
    @GET("movie/{id}/videos")
    suspend fun getMovieVideos(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbVideos

    /** See [getMovieVideos]: the series twin of the same light call. */
    @GET("tv/{id}/videos")
    suspend fun getTvVideos(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbVideos

    @GET("movie/{id}/external_ids")
    suspend fun getMovieExternalIds(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbExternalIds

    @GET("tv/{id}/external_ids")
    suspend fun getTvExternalIds(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbExternalIds

    @GET("person/{id}")
    suspend fun getPerson(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("append_to_response") append: String = "combined_credits",
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbPersonDetail

    /**
     * TMDB's own similarity endpoint: "which titles are most like this one".
     *
     * The results are the movie/tv list shape - the same items a detail
     * payload's `recommendations` carries - so they parse as
     * [TmdbRecommendations] and feed the blend's fill-only tier. Separate from
     * `recommendations`, which is a different (and shorter) TMDB list: on titles
     * where the recommendation blob is thin, this is what still fills the row.
     */
    @GET("movie/{id}/similar")
    suspend fun getMovieSimilar(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbRecommendations

    /** See [getMovieSimilar]. */
    @GET("tv/{id}/similar")
    suspend fun getTvSimilar(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbRecommendations

    @GET("collection/{id}")
    suspend fun getCollection(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbCollectionDetail

    /**
     * A COLLECTION's own images, for the collection tiles on the browse and
     * search screens.
     *
     * A collection is not a title: `GET /collection/{id}` carries no `images`
     * to append to, so a collection card cannot reach the card ranking through
     * [getMovie]/[getTv] and has to be asked for separately. The response is
     * language-restricted exactly the same way ([imageLanguage]) so the same
     * rule ranks it (see [bestCardBackdropPath]).
     *
     * It holds `backdrops` and `posters` and nothing else - TMDB publishes no
     * logo set for a collection - so a collection card can be given the
     * textless-ranked backdrop but never a corner clearlogo, and keeps its plain
     * title where every other card draws a wordmark.
     */
    @GET("collection/{id}/images")
    suspend fun getCollectionImages(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("include_image_language") imageLanguage: String = TmdbLanguage.imageLanguage()
    ): TmdbImagesResponse

    /**
     * Shows airing in the next seven days - the real "airing now" feed, as
     * opposed to a discover window. Item shape matches a discover response.
     */
    @GET("tv/on_the_air")
    suspend fun getTvOnTheAir(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    /**
     * The weekly trending feed. Named apart from [getTrendingMovies] /
     * [getTrendingTv] because those return the search-shaped model; these return
     * the discover shape the rail builders already consume.
     */
    @GET("trending/movie/week")
    suspend fun getTrendingMoviesDiscover(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    @GET("trending/tv/week")
    suspend fun getTrendingTvDiscover(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    /**
     * The day's trending feed - the same discover shape as the week pair above,
     * and the phone Home billboard's default source.
     *
     * Deliberately a second pair rather than a cached read of the week feed: a
     * billboard that opens the phone is "what is hot today", and the week list
     * is a different list that lags the day list by up to six days.
     */
    @GET("trending/movie/day")
    suspend fun getTrendingMoviesDayDiscover(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    @GET("trending/tv/day")
    suspend fun getTrendingTvDayDiscover(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    @GET("discover/movie")
    suspend fun discoverMovieByCompany(
        // A string, not an Int: TMDB's with_companies takes pipe-joined ids
        // with OR semantics, which is how a rebranded brand's split catalog is
        // fetched in one request (see [resolveCompanyUnion] in CompanyUnions.kt).
        @Query("with_companies") companyIds: String,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("primary_release_date.lte") releaseDateLte: String? = null,
        // The feature/short cut on a movie RECENT rail (spec 2026-11-14, F2).
        // Movie-only on purpose: the /discover/tv twins below have no such
        // parameter, because a series' runtime is per EPISODE.
        @Query("with_runtime.gte") withRuntimeGte: Int? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/tv")
    suspend fun discoverTvByCompany(
        // See discoverMovieByCompany: pipe-joined ids, OR semantics.
        @Query("with_companies") companyIds: String,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/movie")
    suspend fun discoverMovieByGenre(
        @Query("with_genres") genreId: Int,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("primary_release_date.lte") releaseDateLte: String? = null,
        // Movie RECENT only - see discoverMovieByCompany.
        @Query("with_runtime.gte") withRuntimeGte: Int? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/tv")
    suspend fun discoverTvByGenre(
        @Query("with_genres") genreId: Int,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/movie")
    suspend fun discoverMovieByKeyword(
        @Query("with_keywords") keywordId: Int,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("primary_release_date.lte") releaseDateLte: String? = null,
        // Movie RECENT only - see discoverMovieByCompany.
        @Query("with_runtime.gte") withRuntimeGte: Int? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/tv")
    suspend fun discoverTvByKeyword(
        @Query("with_keywords") keywordId: Int,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("discover/tv")
    suspend fun discoverByNetwork(
        @Query("with_networks") networkId: Int,
        @Query("api_key") apiKey: String,
        @Query("sort_by") sortBy: String,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbDiscoverResponse

    @GET("tv/{id}/season/{season_number}")
    suspend fun getSeasonDetail(
        @Path("id") id: Int,
        @Path("season_number") seasonNumber: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbSeasonDetail

    /**
     * A season's poster list, language-restricted the same way as show art.
     *
     * The primary `poster_path` on [getSeasonDetail] can be any language when
     * TMDB has no English season poster, so season posters come from this list
     * and are ranked by allowed language before votes and width.
     */
    @GET("tv/{id}/season/{season_number}/images")
    suspend fun getSeasonImages(
        @Path("id") id: Int,
        @Path("season_number") seasonNumber: Int,
        @Query("api_key") apiKey: String,
        @Query("include_image_language") imageLanguage: String = TmdbLanguage.imageLanguage()
    ): TmdbImagesResponse

    // ---- NEW: Search screen support (actors, studios/networks, genres) ----

    @GET("search/person")
    suspend fun searchPerson(
        @Query("query") query: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage(),
        @Query("page") page: Int = 1
    ): TmdbSearchPersonResponse

    @GET("search/company")
    suspend fun searchCompany(
        @Query("query") query: String,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1
    ): TmdbSearchCompanyResponse

    @GET("search/keyword")
    suspend fun searchKeyword(
        @Query("query") query: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
        @Query("page") page: Int = 1
    ): TmdbSearchKeywordResponse

    // A KEYWORD'S OWN TITLES (spec 2026-11-18, F1). The Tag page discovers by
    // keyword through discover/movie|tv below; these two are the plain lists -
    // no vote floor, no sort knob - which is what the kids ceiling needs to
    // answer "is anything under this keyword allowed?".
    //
    // NOTE the asymmetry: THESE accept include_adult, while search/keyword does
    // not (F3). Adding it there would be a silent no-op; here it keeps TMDB's
    // hard-core entries out of the list the ceiling walks.
    @GET("keyword/{keyword_id}")
    suspend fun getKeyword(
        @Path("keyword_id") keywordId: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbSearchKeywordResult

    @GET("keyword/{keyword_id}/movies")
    suspend fun getKeywordMovies(
        @Path("keyword_id") keywordId: Int,
        @Query("api_key") apiKey: String,
        @Query("include_adult") includeAdult: Boolean = false,
        @Query("page") page: Int = 1
    ): TmdbSearchTitleResponse

    @GET("keyword/{keyword_id}/tv")
    suspend fun getKeywordTv(
        @Path("keyword_id") keywordId: Int,
        @Query("api_key") apiKey: String,
        @Query("include_adult") includeAdult: Boolean = false,
        @Query("page") page: Int = 1
    ): TmdbSearchTitleResponse

    @GET("search/collection")
suspend fun searchCollection(
    @Query("query") query: String,
    @Query("api_key") apiKey: String,
    @Query("language") language: String? = TmdbLanguage.railLanguageTag(),
    @Query("page") page: Int = 1
): TmdbSearchCollectionResponse

    // TMDB pages both title searches (20 hits a page, `total_results` /
    // `total_pages` in the body). The page is explicit here for the same reason
    // it already is on searchKeyword above: a broad query's first page used to
    // be the whole result set, and nothing on screen said so.
    @GET("search/movie")
    suspend fun searchMovie(
        @Query("query") query: String,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbSearchTitleResponse

    @GET("search/tv")
    suspend fun searchTv(
        @Query("query") query: String,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("language") language: String? = TmdbLanguage.metadataLanguage()
    ): TmdbSearchTitleResponse

    @GET("genre/movie/list")
    suspend fun getMovieGenreList(
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = null
    ): TmdbGenreListResponse

    @GET("genre/tv/list")
    suspend fun getTvGenreList(
        @Query("api_key") apiKey: String,
        @Query("language") language: String? = null
    ): TmdbGenreListResponse

    // ---- KB collections: generic discover with the full filter set ----

    @GET("discover/movie")
    suspend fun discoverMovieGeneric(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("sort_by") sortBy: String? = null,
        @Query("with_genres") withGenres: String? = null,
        @Query("without_genres") withoutGenres: String? = null,
        @Query("with_keywords") withKeywords: String? = null,
        @Query("without_keywords") withoutKeywords: String? = null,
        @Query("with_companies") withCompanies: String? = null,
        @Query("without_companies") withoutCompanies: String? = null,
        @Query("with_networks") withNetworks: String? = null,
        @Query("with_watch_providers") withWatchProviders: String? = null,
        @Query("without_watch_providers") withoutWatchProviders: String? = null,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("vote_average.gte") voteAverageGte: Int? = null,
        @Query("vote_average.lte") voteAverageLte: Int? = null,
        @Query("primary_release_date.gte") primaryReleaseDateGte: String? = null,
        @Query("primary_release_date.lte") primaryReleaseDateLte: String? = null,
        @Query("first_air_date.gte") firstAirDateGte: String? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        // Runtime window in minutes; certification is a country + value pair
        // ("US" + "PG-13"). with_cast is movie-only, so it is not sent to
        // /discover/tv (see the TV twin below).
        @Query("with_runtime.gte") withRuntimeGte: Int? = null,
        @Query("with_runtime.lte") withRuntimeLte: Int? = null,
        @Query("with_cast") withCast: String? = null,
        @Query("certification_country") certificationCountry: String? = null,
        @Query("certification") certification: String? = null,
        // "This rating or milder" (TMDB's own comparison on the country's
        // scale). Separate from the exact-match `certification` above, which
        // cannot express it: `certification=PG` excludes G. See KBFilters.
        @Query("certification.lte") certificationLte: String? = null,
        // Release types (4 = digital, 5 = physical, 2,3 = theatrical) and the
        // REGION they are read against: TMDB resolves a release type per
        // country, so the two are one rule. Movie-only, like with_cast above.
        @Query("with_release_type") withReleaseType: String? = null,
        @Query("region") region: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    // TV twin of the generic discover: TV date filters (first_air_date.*)
    // only exist on /discover/tv, so KB TV sources must hit that endpoint.
    @GET("discover/tv")
    suspend fun discoverTvGeneric(
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("sort_by") sortBy: String? = null,
        @Query("with_genres") withGenres: String? = null,
        @Query("without_genres") withoutGenres: String? = null,
        @Query("with_keywords") withKeywords: String? = null,
        @Query("without_keywords") withoutKeywords: String? = null,
        @Query("with_companies") withCompanies: String? = null,
        @Query("without_companies") withoutCompanies: String? = null,
        @Query("with_networks") withNetworks: String? = null,
        @Query("with_watch_providers") withWatchProviders: String? = null,
        @Query("without_watch_providers") withoutWatchProviders: String? = null,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("vote_average.gte") voteAverageGte: Int? = null,
        @Query("vote_average.lte") voteAverageLte: Int? = null,
        @Query("first_air_date.gte") firstAirDateGte: String? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null,
        // Runtime window (episode runtime on TV), certification country +
        // value, and the two TV shape filters.
        @Query("with_runtime.gte") withRuntimeGte: Int? = null,
        @Query("with_runtime.lte") withRuntimeLte: Int? = null,
        @Query("certification_country") certificationCountry: String? = null,
        @Query("certification") certification: String? = null,
        // The ceiling twin of `certification`. Sent here for symmetry with
        // the movie endpoint, but /discover/tv documents NO certification
        // filter (unlike /discover/movie), so this is a parameter TMDB may
        // ignore - a series row's rating is held by the app's own ceiling
        // check (TmdbRepository.kidsFilterMetas), not by this.
        @Query("certification.lte") certificationLte: String? = null,
        @Query("with_status") withStatus: String? = null,
        @Query("with_type") withType: String? = null,
        @Query("without_networks") withoutNetworks: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbDiscoverResponse

    // KB "LIST" sources point at a TMDB list id (/list/{id} items).
    @GET("list/{id}")
    suspend fun getListItems(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String,
        @Query("page") page: Int = 1,
        @Query("sort_by") sortBy: String? = null,
        @Query("language") language: String? = TmdbLanguage.railLanguageTag()
    ): TmdbListDetailResponse

    // ---- Studio / network screen support ----

    @GET("company/{id}/images")
    suspend fun getCompanyImages(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbCompanyImages

    @GET("company/{id}")
    suspend fun getCompanyDetail(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbCompanyDetail

    // The US watch-provider registry: every streaming service TMDB knows,
    // each with its own brand logo. The only logo source for services whose
    // company/network pages carry no artwork (see
    // TmdbRepository.watchProviderLogoUrl).
    @GET("watch/providers/movie")
    suspend fun getWatchProvidersMovie(
        @Query("watch_region") watchRegion: String,
        @Query("api_key") apiKey: String
    ): TmdbWatchProviderList

    @GET("watch/providers/tv")
    suspend fun getWatchProvidersTv(
        @Query("watch_region") watchRegion: String,
        @Query("api_key") apiKey: String
    ): TmdbWatchProviderList

    // Networks are a separate TMDB ID space from companies, so they need
    // their own endpoints (a network id is NOT a valid company id).
    @GET("network/{id}/images")
    suspend fun getNetworkImages(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbCompanyImages

    @GET("network/{id}")
    suspend fun getNetworkDetail(
        @Path("id") id: Int,
        @Query("api_key") apiKey: String
    ): TmdbCompanyDetail
}
