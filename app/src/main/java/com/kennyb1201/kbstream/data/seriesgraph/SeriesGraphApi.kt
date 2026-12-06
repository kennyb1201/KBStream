package com.kennyb1201.kbstream.data.seriesgraph

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path

/**
 * SeriesGraph's per-episode ratings, one show at a time.
 *
 * SeriesGraph is a ratings site for TV episodes (seriesgraph.com); the endpoint
 * below is the one its own show pages read, and it answers without a key. It is
 * **not** a documented API - Nuvio's Android TV client calls the same path for
 * the same purpose ("Load episode ratings straight from SeriesGraph", 1.2.0),
 * which is the only reason its shape is known. Everything here is therefore
 * defensive: only the fields the cards need are modelled, a missing or
 * nonsensical value is dropped rather than defaulted, and the repository caches
 * the whole show so a season walk costs no extra requests.
 *
 * The scores are IMDb's: `vote_average` matched `imdb_rating` on every episode
 * sampled when this was written (2026-12-06), so the card's IMDB plate is the
 * truthful label for them.
 */
interface SeriesGraphApi {
    /**
     * Every season of the show, each with its episodes.
     *
     * Keyed by TMDB id because SeriesGraph's show pages are
     * (`seriesgraph.com/show/1396-breaking-bad` is TMDB 1396); the same show
     * under an IMDb id is not addressable here.
     */
    @GET("api/shows/{tmdbId}/season-ratings")
    suspend fun getSeasonRatings(
        @Path("tmdbId") tmdbId: Int,
    ): List<SeriesGraphSeason>
}

/**
 * The service over [client], pointed at SeriesGraph.
 *
 * A factory, like [com.kennyb1201.kbstream.data.omdb.omdbRetrofitApi], so the
 * wire contract - the host, the path and the snake_case JSON keys - can be
 * exercised against the real Retrofit + Moshi stack instead of assumed.
 *
 * No key: the endpoint is public. The caller supplies the client so production
 * passes the app's shared base client (no logging interceptor, so no response
 * body ever reaches a log).
 */
internal fun seriesGraphRetrofitApi(client: OkHttpClient): SeriesGraphApi =
    Retrofit.Builder()
        .baseUrl(SERIES_GRAPH_BASE_URL)
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(seriesGraphMoshi))
        .build()
        .create(SeriesGraphApi::class.java)

/** Trailing slash required by Retrofit for a relative path. */
internal const val SERIES_GRAPH_BASE_URL = "https://seriesgraph.com/"

private val seriesGraphMoshi = Moshi.Builder()
    .addLast(KotlinJsonAdapterFactory())
    .build()

/**
 * One season of a show. [seasonNumber] here is the season's own number; the
 * episodes carry their TMDB mapping separately.
 */
@JsonClass(generateAdapter = true)
data class SeriesGraphSeason(
    @Json(name = "season_number") val seasonNumber: Int? = null,
    @Json(name = "episodes") val episodes: List<SeriesGraphEpisode>? = null,
)

/**
 * One episode. [tmdbSeasonNumber]/[tmdbEpisodeNumber] are the numbers this app
 * already keys its cards by; [seasonNumber]/[episodeNumber] are SeriesGraph's
 * own (they can differ for shows it lists with absolute numbering), so the TMDB
 * pair is preferred and the other is only a fallback.
 */
@JsonClass(generateAdapter = true)
data class SeriesGraphEpisode(
    @Json(name = "season_number") val seasonNumber: Int? = null,
    @Json(name = "episode_number") val episodeNumber: Int? = null,
    @Json(name = "tmdb_season_number") val tmdbSeasonNumber: Int? = null,
    @Json(name = "tmdb_episode_number") val tmdbEpisodeNumber: Int? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    /**
     * MyAnimeList's score for the episode, on its usual 0..10 scale. Anime only:
     * OMDb has no equivalent, and the app's title-level MAL chip comes from
     * MDBList, so this is the only per-episode MAL figure available.
     */
    @Json(name = "mal_score") val malScore: Double? = null,
)
