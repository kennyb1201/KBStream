package com.kennyb1201.kbstream.data.simkl

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface SimklApiService {

    /*
     * AUTH V2 (spec 2026-11-16). The PIN flow this interface used to expose
     * (`GET oauth/pin` + `GET oauth/pin/{userCode}`) is retired by Simkl around
     * April 2027; these four are its replacement. A public client sends only
     * its client_id - there is still no secret anywhere in this file, and
     * SimklClientConfigTest fails the build if one is ever added.
     */
    @POST("oauth2/device")
    suspend fun requestDeviceCode(
        @Body body: SimklDeviceAuthRequest
    ): Response<SimklDeviceCodeResponse>

    /** One poll. `authorization_pending` is the ordinary answer while unapproved. */
    @POST("oauth2/token")
    suspend fun pollDeviceToken(
        @Body body: SimklDeviceTokenRequest
    ): Response<SimklTokenResponse>

    /**
     * The refresh grant. Simkl returns the SAME refresh token with a new
     * access token, and the previous access token stops working immediately -
     * so a refresh must be single-flight (one caller at a time), never raced.
     */
    @POST("oauth2/token")
    suspend fun refreshToken(
        @Body body: SimklRefreshRequest
    ): Response<SimklTokenResponse>

    /** Always 200, even for a token that never existed (RFC 7009 anti-probing). */
    @POST("oauth2/revoke")
    suspend fun revoke(
        @Body body: SimklRevokeRequest
    ): Response<Unit>

    @GET("sync/activities")
    suspend fun getActivities(
        @Header("Authorization") authorization: String
    ): SimklActivitiesResponse

    @GET("users/settings")
    suspend fun getUserSettings(
        @Header("Authorization") authorization: String
    ): SimklUserSettingsResponse

    @GET("sync/playback")
    suspend fun getPlayback(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String? = "full"
    ): List<SimklPlaybackItem>

    @GET("sync/all-items/shows/watching")
    suspend fun getWatchingShows(
        @Header("Authorization") authorization: String,
        @Query("date_from") dateFrom: String? = null,
        @Query("extended") extended: String? = "full"
    ): SimklWatchingShowsResponse

    /**
     * The completed list, slim: just the per-show tallies Continue Watching
     * gates on. Deliberately slim - every-episode payload is a lot to download
     * just to learn whether a finished show has aired episodes left - and since
     * the request-cut spec (2026-11-30) the only variant here: the detailed one
     * had no caller and was removed so nobody later "fixed" the tallies walk by
     * switching to it.
     */
    @GET("sync/all-items/shows/completed")
    suspend fun getCompletedShows(
        @Header("Authorization") authorization: String,
        @Query("date_from") dateFrom: String? = null,
        @Query("extended") extended: String? = "full",
        @Query("page") page: Int = 1
    ): SimklWatchingShowsResponse

    @GET("sync/all-items/shows")
    suspend fun getAllShowItems(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String = "full",
        @Query("include_all_episodes") includeAllEpisodes: String = "original",
        @Query("episode_watched_at") episodeWatchedAt: String = "yes"
    ): Response<SimklAllShowsResponse>

    @GET("sync/all-items/movies/completed")
    suspend fun getCompletedMovies(
        @Header("Authorization") authorization: String,
        @Query("date_from") dateFrom: String? = null,
        @Query("extended") extended: String? = "full"
    ): Response<SimklCompletedMoviesResponse>

    /** Hold/dropped/custom-list raw reads (spec 2026-12-16, F2 + F3). */
    @GET("sync/all-items/shows/{status}")
    suspend fun getStatusShowsRaw(
        @Header("Authorization") authorization: String,
        @Path("status") status: String,
        @Query("extended") extended: String? = "full"
    ): Response<ResponseBody>

    @GET("sync/all-items/movies/{status}")
    suspend fun getStatusMoviesRaw(
        @Header("Authorization") authorization: String,
        @Path("status") status: String,
        @Query("extended") extended: String? = "full"
    ): Response<ResponseBody>

    @GET("sync/all-items/anime/{status}")
    suspend fun getStatusAnimeRaw(
        @Header("Authorization") authorization: String,
        @Path("status") status: String,
        @Query("extended") extended: String? = "full"
    ): Response<ResponseBody>

    @GET("lists/user/{userId}")
    suspend fun getCustomListsRaw(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: String
    ): Response<ResponseBody>

    @GET("lists/{id}")
    suspend fun getCustomListItemsRaw(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 500
    ): Response<ResponseBody>

    @POST("lists/{id}/items")
    suspend fun addCustomListItems(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body body: SimklListItemsRequest
    ): Response<ResponseBody>

    @POST("lists/{id}/items/remove")
    suspend fun removeCustomListItems(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body body: SimklListItemsRequest
    ): Response<ResponseBody>

    @GET("sync/all-items/movies")
    suspend fun getAllMovieItems(
    @Header("Authorization") authorization: String,
    @Query("date_from") dateFrom: String? = null,
    @Query("extended") extended: String? = "full"
    ): Response<SimklCompletedMoviesResponse>

    @POST("sync/history")
    suspend fun addToWatchedHistory(
        @Header("Authorization") authorization: String,
        @Body body: SimklHistoryRequest
    ): Response<ResponseBody>

    /*
     * Outbound "mark unwatched" (POST /sync/history/remove). Simkl's
     * supported way to undo a watched mark; DELETE /sync/history is not
     * handled and silently leaves the item in history. Sending the same
     * movie/show payload with no seasons removes the whole title from the
     * user's Simkl history, which un-watches it there.
     */
    @POST("sync/history/remove")
    suspend fun removeFromWatchedHistory(
        @Header("Authorization") authorization: String,
        @Body body: SimklHistoryRequest
    ): Response<ResponseBody>

    /*
     * Outbound "Remove from Continue Watching" for Simkl-backed cards:
     * DELETE /sync/playback/{id} drops the paused playback session (the
     * progress record behind the Continue Watching feed) so the title stops
     * coming back from the remote feed. 204 on success; 404 when the
     * session is already gone.
     */
    @DELETE("sync/playback/{id}")
    suspend fun deletePlaybackSession(
        @Path("id") id: Int,
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    /*
     * Watchlist (Plan to Watch) read: all-items with the plantowatch
     * status. Covers both movies and shows in one call per type; movies
     * use the movies type, series the shows type.
     */
    @GET("sync/all-items/movies/plantowatch")
    suspend fun getWatchlistMovies(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String? = "full"
    ): Response<SimklWatchlistMoviesResponse>

    @GET("sync/all-items/shows/plantowatch")
    suspend fun getWatchlistShows(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String? = "full"
    ): Response<SimklWatchlistShowsResponse>

    /*
     * Watchlist write: POST /sync/add-to-list moves an item into a
     * watchlist status (plantowatch here) WITHOUT recording a watch
     * event — exactly the "Add to Library" semantics. `to` sits on each
     * ITEM, not at the request root; the server rejects a root-only `to`
     * with 400 empty_field. The response reports what landed, which is why
     * it is parsed rather than merely checked for success.
     */
    @POST("sync/add-to-list")
    suspend fun addToWatchlist(
        @Header("Authorization") authorization: String,
        @Body body: SimklAddToListRequest
    ): Response<SimklAddToListResponse>

    /*
     * Ratings (the taste signals' outbound half): POST /sync/ratings adds or
     * overwrites one title's 1-10 rating, POST /sync/ratings/remove takes it
     * back. One title per call, same as Trakt's leg - a thumb press is one
     * title and batching is a later optimisation.
     *
     * The response is parsed rather than merely status-checked: Simkl's sync
     * endpoints answer 2xx even for an item its resolver could not match, so
     * the body is the only thing that tells a save from a miss (the same
     * reason SimklAddToListResponse is parsed). The bucket key names are what
     * the landing probe confirms.
     */
    @POST("sync/ratings")
    suspend fun addRatings(
        @Header("Authorization") authorization: String,
        @Body body: SimklRatingsRequest
    ): Response<SimklRatingsResponse>

    @POST("sync/ratings/remove")
    suspend fun removeRatings(
        @Header("Authorization") authorization: String,
        @Body body: SimklRatingsRequest
    ): Response<SimklRatingsResponse>

    @POST("scrobble/start")
    suspend fun scrobbleStart(
        @Header("Authorization") authorization: String,
        @Body body: SimklScrobbleRequest
    ): Response<ResponseBody>

    @POST("scrobble/pause")
    suspend fun scrobblePause(
        @Header("Authorization") authorization: String,
        @Body body: SimklScrobbleRequest
    ): Response<ResponseBody>

    @POST("scrobble/stop")
    suspend fun scrobbleStop(
        @Header("Authorization") authorization: String,
        @Body body: SimklScrobbleRequest
    ): Response<ResponseBody>

}
