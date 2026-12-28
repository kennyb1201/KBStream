package com.kennyb1201.kbstream.data.trakt

import okhttp3.Interceptor
import okhttp3.ResponseBody
import okhttp3.Response as OkHttpResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.PUT
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Trakt's OAuth surface plus the reads and writes the integration uses
 * (scrobble, watch history, watched snapshot, user lists, comments).
 *
 * Every answer that can legitimately be an error is returned as a
 * [Response] rather than as a parsed body, because Trakt's device flow
 * communicates its state through status codes: 400 while the viewer has not
 * approved yet is the NORMAL case, not a failure. Throwing on it would turn
 * polling into a crash loop (see [TraktDeviceFlowRules] for what each code
 * means).
 */
interface TraktApiService {

    @POST("oauth/device/code")
    suspend fun requestDeviceCode(
        @Body body: TraktDeviceCodeRequest
    ): TraktDeviceCodeResponse

    @POST("oauth/device/token")
    suspend fun pollDeviceToken(
        @Body body: TraktDeviceTokenRequest
    ): Response<TraktTokenResponse>

    @POST("oauth/token")
    suspend fun refreshToken(
        @Body body: TraktRefreshRequest
    ): Response<TraktTokenResponse>

    @POST("oauth/revoke")
    suspend fun revokeToken(
        @Header("Authorization") authorization: String,
        @Body body: TraktRevokeRequest
    ): Response<Unit>

    @GET("users/settings")
    suspend fun userSettings(
        @Header("Authorization") authorization: String
    ): TraktUserSettings

    // -------------------------------------------------------------------
    // Playback and watch state
    // -------------------------------------------------------------------

    /**
     * `POST /scrobble/{start,pause,stop}`.
     *
     * 201 carries the recorded action; 409 means Trakt ignored it (the viewer
     * had already watched the item, or the session was too short). Both are
     * answers, not failures, so the body stays unparsed when it is not 2xx.
     */
    @POST("scrobble/{action}")
    suspend fun scrobble(
        @Path("action") action: String,
        @Header("Authorization") authorization: String,
        @Body body: TraktScrobbleRequest
    ): Response<TraktScrobbleResponse>

    /** `POST /sync/history` - mark a movie or episode watched. */
    @POST("sync/history")
    suspend fun addToHistory(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `POST /sync/history/remove` - the exact inverse of the above. */
    @POST("sync/history/remove")
    suspend fun removeFromHistory(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<ResponseBody>

    /**
     * The account's watched shows, with their watched episodes nested.
     *
     * Trakt pages this read at [limit] per page (100 when the caller says
     * nothing), so a single call is page 1 only: the repository walks the
     * pages rather than trusting one answer to be the whole history.
     */
    @GET("sync/watched/shows")
    suspend fun watchedShows(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100,
        /**
         * `progress` is REQUIRED for the seasons array, since Trakt's
         * 2026-06-30 change: a live account checked in July 2026 returned 100
         * shows with 0 seasons and 0 episodes without it, and 1,235 episodes
         * with it (trakt-api discussion #775, issue #875). This read has always
         * fed Continue Watching's episode union and [TraktWatchedSnapshot], so
         * without the parameter those rows arrived empty and the union silently
         * contributed nothing - the app never lost a call, it lost the payload.
         *
         * `progress` is also the only level that serves `aired_episodes` beside
         * the breakdown; `full` no longer does on this route (issue #837), which
         * is why the checkmark cannot be proven from here - see [TraktShowWatch].
         */
        @Query("extended") extended: String = "progress"
    ): Response<List<TraktWatchedShow>>

    /** The account's watched movies, one page at a time (see [watchedShows]). */
    @GET("sync/watched/movies")
    suspend fun watchedMovies(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktWatchedMovie>>

    /**
     * Paused movie sessions, newest first - Trakt's own resume points.
     *
     * The read that lets Trakt be the authoritative resume source on another
     * device (see [com.kennyb1201.kbstream.data.settings.ResumeAuthority]).
     */
    /**
     * What changed on the account, per section (F1).
     *
     * One cheap call that answers "did anything watched move?". Trakt sends a
     * timestamp per section; [TraktWatchedStamps] keeps the two the watched
     * snapshot is built from.
     */
    @GET("sync/last_activities")
    suspend fun lastActivities(
        @Header("Authorization") authorization: String
    ): Response<TraktLastActivities>

    @GET("sync/playback/movies")
    suspend fun playbackMovies(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktPlaybackItem>>

    /** Paused episode sessions, newest first. */
    @GET("sync/playback/episodes")
    suspend fun playbackEpisodes(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100
    ): Response<List<TraktPlaybackItem>>

    /** `DELETE /sync/playback/{id}` - drop one paused session. */
    @DELETE("sync/playback/{id}")
    suspend fun deletePlaybackSession(
        @Header("Authorization") authorization: String,
        @Path("id") id: Long
    ): Response<Unit>

    /**
     * The account's watchlist, newest first.
     *
     * Trakt returns one row per title with a `movie` or `show` object; the
     * `extended=full,images` read is what carries title/year and artwork, so
     * the Library tab does not need a TMDB lookup per row just to draw it.
     */
    @GET("sync/watchlist")
    suspend fun watchlist(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListItem>>

    /**
     * One media-type half of the watchlist (`movies` or `shows`).
     *
     * The documented watchlist route takes the media type as a path segment;
     * the bare endpoint above is kept only as a fallback for older responses.
     */
    @GET("sync/watchlist/{type}/rank/asc")
    suspend fun watchlistByRank(
        @Header("Authorization") authorization: String,
        @Path("type") type: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListItem>>

    /** `POST /sync/watchlist` - the Library's add mirror. */
    @POST("sync/watchlist")
    suspend fun addToWatchlist(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `POST /sync/watchlist/remove` - the watchlist's removal write. */
    @POST("sync/watchlist/remove")
    suspend fun removeFromWatchlist(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `GET /sync/collection/movies` - paged, extended full,images. */
    @GET("sync/collection/movies")
    suspend fun collectionMovies(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktCollectionMovie>>

    /** `GET /sync/collection/shows` - paged, extended full,images. */
    @GET("sync/collection/shows")
    suspend fun collectionShows(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktCollectionShow>>

    /** `POST /sync/collection` - add one title to the collection. */
    @POST("sync/collection")
    suspend fun addToCollection(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `POST /sync/collection/remove` - remove one title from the collection. */
    @POST("sync/collection/remove")
    suspend fun removeFromCollection(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `GET /sync/favorites/{type}/rank/asc` - paged favorites half by rank. */
    @GET("sync/favorites/{type}/rank/asc")
    suspend fun favoritesByRank(
        @Header("Authorization") authorization: String,
        @Path("type") type: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListItem>>

    /** `POST /sync/favorites` - add one title to favorites. */
    @POST("sync/favorites")
    suspend fun addToFavorites(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `POST /sync/favorites/remove` - remove one title from favorites. */
    @POST("sync/favorites/remove")
    suspend fun removeFromFavorites(
        @Header("Authorization") authorization: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    // -------------------------------------------------------------------
    // Ratings (the taste signals' outbound half)
    // -------------------------------------------------------------------

    /**
     * `POST /sync/ratings` - one title's 1-10 rating, added or overwritten.
     *
     * One title per call by design: a thumb press is one title, the guard's
     * budget is 900 calls per 5 minutes, and batching is a later optimisation
     * rather than a landing-time ambiguity about which entry failed.
     */
    @POST("sync/ratings")
    suspend fun addRatings(
        @Header("Authorization") authorization: String,
        @Body body: TraktRatingsRequest
    ): Response<TraktRatingsResponse>

    /**
     * `POST /sync/ratings/remove` - the exact inverse, sent when the viewer
     * takes their signal back. Trakt matches the entry on its ids.
     */
    @POST("sync/ratings/remove")
    suspend fun removeRatings(
        @Header("Authorization") authorization: String,
        @Body body: TraktRatingsRequest
    ): Response<TraktRatingsResponse>

    /** The authenticated account's personal lists. */
    @GET("users/me/lists")
    suspend fun userLists(
        @Header("Authorization") authorization: String,
        @Query("extended") extended: String = "full"
    ): Response<List<TraktUserList>>

    /**
     * A user list's items, one media type at a time.
     *
     * Trakt has no all-types GET here: `/items/{type}` is the documented read,
     * so the repository asks for movies and shows and merges them.
     * `extended=full,images` is what carries the title/year and the artwork.
     */
    @GET("users/{user}/lists/{listId}/items/{type}")
    suspend fun listItems(
        @Path("user") user: String,
        @Path("listId") listId: String,
        @Path("type") type: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListItem>>

    /**
     * `POST /users/me/lists` - a new personal list on the authenticated account.
     *
     * Trakt answers 201 with the created list, which is the only place its id
     * and slug come from: the rail is re-read after the write rather than
     * guessing the row, so a create that landed still shows up even if this
     * response was unreadable.
     */
    @POST("users/me/lists")
    suspend fun createList(
        @Header("Authorization") authorization: String,
        @Body body: TraktListWriteRequest
    ): Response<TraktUserList>

    /**
     * `PUT /users/me/lists/{listId}` - a list's metadata.
     *
     * Fields left out of the body keep their saved value (see
     * [TraktListWriteRequest]), which is what makes a rename a rename.
     */
    @PUT("users/me/lists/{listId}")
    suspend fun updateList(
        @Header("Authorization") authorization: String,
        @Path("listId") listId: String,
        @Body body: TraktListWriteRequest
    ): Response<TraktUserList>

    /** `DELETE /users/me/lists/{listId}` - a hard delete on Trakt's side. */
    @DELETE("users/me/lists/{listId}")
    suspend fun deleteList(
        @Header("Authorization") authorization: String,
        @Path("listId") listId: String
    ): Response<Unit>

    /** `POST /users/me/lists/{listId}/items` - an item add. */
    @POST("users/me/lists/{listId}/items")
    suspend fun addToList(
        @Header("Authorization") authorization: String,
        @Path("listId") listId: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** `POST /users/me/lists/{listId}/items/remove`. */
    @POST("users/me/lists/{listId}/items/remove")
    suspend fun removeFromList(
        @Header("Authorization") authorization: String,
        @Path("listId") listId: String,
        @Body body: TraktSyncHistoryRequest
    ): Response<Unit>

    /** The same read for an export that named only the list id. */
    @GET("lists/{listId}/items/{type}")
    suspend fun listItemsById(
        @Path("listId") listId: String,
        @Path("type") type: String,
        @Query("extended") extended: String = "full,images",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListItem>>

    // -------------------------------------------------------------------
    // Public list browsing (Settings → Trakt → Browse public lists)
    // -------------------------------------------------------------------

    /**
     * `GET /lists/popular` - the long-term popular public lists.
     *
     * OAuth is optional on Trakt's side but this app always sends it: the read
     * is per-account-language and, more importantly, one token path means the
     * browse surface's "am I connected?" gate and its requests agree.
     *
     * Trakt returns page-sized rows and names the page count in
     * `X-Pagination-Page-Count`; the repository walks a bounded number of them
     * (see [com.kennyb1201.kbstream.data.publiclists.PublicListRules.MAX_PAGES]).
     */
    @GET("lists/popular")
    suspend fun popularLists(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListDiscoveryRow>>

    /** `GET /lists/trending` - lists by current activity (same row shape). */
    @GET("lists/trending")
    suspend fun trendingLists(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListDiscoveryRow>>

    /**
     * `GET /search/list` - a text search over public list NAMES.
     *
     * `{type}` is Trakt's search type, `list` here; the query never reaches
     * titles, which is spec F3's rule as much as the endpoint's.
     */
    @GET("search/{type}")
    suspend fun searchByType(
        @Header("Authorization") authorization: String,
        @Path("type") type: String,
        @Query("query") query: String,
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktListSearchRow>>

    /**
     * `GET /users/{id}/likes/{type}` with `type=lists` - the lists this account
     * has liked, i.e. what a save puts on the Library rail.
     */
    @GET("users/{user}/likes/{type}")
    suspend fun likedLists(
        @Header("Authorization") authorization: String,
        @Path("user") user: String = "me",
        @Path("type") type: String = "lists",
        @Query("limit") limit: Int = 100,
        @Query("page") page: Int = 1
    ): Response<List<TraktLikedListRow>>

    /**
     * `POST /lists/{id}/like` - the save leg (spec F4, confirmed by docs).
     *
     * Answers 204 with no body, and is idempotent: one like per list per user,
     * so a repeated save is not an error.
     */
    @POST("lists/{id}/like")
    suspend fun likeList(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<Unit>

    /** `DELETE /lists/{id}/like` - the un-save leg, which removes the row. */
    @DELETE("lists/{id}/like")
    suspend fun unlikeList(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<Unit>

    /** Resolves a TMDB id to the Trakt entry (used by the comments read). */
    @GET("search/{idType}/{id}")
    suspend fun searchById(
        @Path("idType") idType: String,
        @Path("id") id: String,
        @Query("type") type: String
    ): Response<List<TraktSearchResult>>

    /**
     * `GET /{type}/{id}/comments/{sort}`.
     *
     * `{id}` accepts a Trakt id, Trakt slug or IMDb id - never a TMDB id, which
     * is why [searchById] exists. `{type}` is the plural path segment
     * ("movies" / "shows").
     */
    @GET("{type}/{id}/comments/{sort}")
    suspend fun comments(
        @Path("type") type: String,
        @Path("id") id: String,
        @Path("sort") sort: String = "likes",
        @Query("extended") extended: String = "full",
        @Query("limit") limit: Int = 20,
        @Query("page") page: Int = 1
    ): Response<List<TraktComment>>

    /**
     * `POST /comments` - the write beside [comments] (spec 2026-11-29, E2).
     *
     * OAuth only (the user token, never the app's client id alone), and unlike
     * the comments PATH this one takes the media as a body object: Trakt
     * resolves the IMDb/TMDB ids itself, so no `searchById` round trip is
     * needed before posting. `201` answers with the created comment, which is
     * what lets the rail show it before the re-read lands.
     */
    @POST("comments")
    suspend fun postComment(
        @Header("Authorization") authorization: String,
        @Body body: TraktPostCommentRequest
    ): Response<TraktComment>
}

/**
 * The two headers Trakt wants on every call: the public API key and the API
 * version.
 *
 * This app is a public client with one key compiled in, so the key is added here
 * rather than at each call site - the same shape as [com.kennyb1201.kbstream.data.simkl.SimklQueryInterceptor],
 * which appends Simkl's id as a query parameter because that is where Simkl wants
 * it.
 */
internal class TraktHeadersInterceptor(
    private val clientId: String = TraktConfig.clientId,
    private val apiVersion: String = TraktConfig.API_VERSION,
    /**
     * Called when a request that CARRIED a Bearer came back 401: the grant is
     * dead, and only a reconnect fixes it (spec audit 2026-11-18, Onboarding
     * M2). Null in tests and for any caller that does not want the observation.
     */
    private val onRefused: (() -> Unit)? = null
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): OkHttpResponse {
        val original = chain.request()
        val request = original.newBuilder()
            .header("trakt-api-key", clientId)
            .header("trakt-api-version", apiVersion)
            .header("Content-Type", "application/json")
            .header("User-Agent", TraktConfig.USER_AGENT)
            .build()
        val response = chain.proceed(request)
        if (
            onRefused != null &&
            // 401 only. Trakt answers 403 for a permission the account lacks
            // (a VIP-only endpoint, a suspended app), and prompting a reconnect
            // for that would be advice that cannot help; a revoked or rotated
            // grant answers 401.
            response.code == 401 &&
            // Only an AUTHENTICATED request can report on the grant: the same
            // status on an unauthenticated call is a client-id problem, and
            // marking the session dead for that would be wrong.
            !original.header("Authorization").isNullOrBlank()
        ) {
            onRefused.invoke()
        }
        return response
    }
}
