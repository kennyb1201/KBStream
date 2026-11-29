package com.kennyb1201.kbstream.data.trakt

import android.util.Log
import com.kennyb1201.kbstream.data.runCatchingCancellable

/*
 * Outbound review writes for [TraktRepository]: POST /comments, the write twin
 * of the read leg in `DetailRatingEnrichment.traktComments`.
 *
 * Same file split and same order as [TraktRatingWrites], for the same reasons:
 * the token first (`validAccessToken` refreshes a due token under the
 * repository's refresh lock, so a post never runs its own exchange), then the
 * id resolution (`idsFor`) so a title Trakt cannot be addressed with is refused
 * before a request is made, then the rate guard, then the call, then
 * `noteRetryAfter` on every answer so a 429 parks every Trakt path.
 *
 * What is DIFFERENT from ratings, on purpose:
 *
 *  - there is no Trakt id lookup. The comments PATH needs a Trakt id or slug;
 *    the POST body takes the media object, so Trakt resolves the IMDb/TMDB ids
 *    itself and `searchById` would only spend a request.
 *  - nothing is queued. A rating is a machine signal the drain can replay; a
 *    review is text the viewer wrote and may have edited or abandoned since. A
 *    failed post stays in the composer, with the text intact, and the viewer
 *    retries (see TraktReviewCompose).
 *  - the outcome carries payloads: the created comment on success (the
 *    optimistic row needs its id and author) and the server's message on a
 *    refusal (Trakt's own wording, which is better than a generic failure).
 */

/**
 * Trakt's own floor for a comment, enforced client-side before the call.
 *
 * Trakt rejects shorter comments, and every client library applies the same
 * floor, so the composer disables Post under it and says why - the rule never
 * becomes a server error the viewer has to interpret.
 */
internal const val TRAKT_REVIEW_MIN_WORDS = 5

/** Words in [text], by the same rule the composer's gate uses. */
internal fun traktReviewWordCount(text: String): Int =
    text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

/** True when [text] is long enough to post. */
internal fun traktReviewLongEnough(text: String): Boolean =
    traktReviewWordCount(text) >= TRAKT_REVIEW_MIN_WORDS

/**
 * What one `POST /comments` came back as.
 *
 * A sealed shape rather than the ratings' plain enum because two cases carry
 * something the caller needs: [Landed] the created comment, [Rejected] the
 * server's own message. The outcomes themselves are the ratings ones - the
 * viewer's next move is what each one names.
 */
internal sealed interface TraktCommentOutcome {

    /**
     * Trakt took the post. [comment] is the 201 body; it is null only when the
     * server answered a 2xx without one, which is still a landed post - the
     * rail's re-read fetches it, there is just no row to insert optimistically.
     */
    data class Landed(val comment: TraktComment?) : TraktCommentOutcome

    /**
     * The grant is gone (401/403). The composer offers the reconnect path and
     * nothing is retried: a retired grant is not something a retry can fix.
     */
    data object Auth : TraktCommentOutcome

    /**
     * Nothing was sent and nothing failed: no client id, no token, a spent
     * budget, or a 429 still parking the leg. The viewer can press Post again.
     */
    data object Paused : TraktCommentOutcome

    /** The title carries no id Trakt can be addressed with. Refused locally. */
    data object NoIds : TraktCommentOutcome

    /**
     * Trakt refused the post itself (a 4xx that is neither auth nor a 429).
     * [message] is the capped server text, shown instead of a generic failure.
     */
    data class Rejected(val message: String?) : TraktCommentOutcome

    /** No usable answer: a transport failure, or any other non-2xx. */
    data object NoAnswer : TraktCommentOutcome
}

/**
 * The composer's "Post" press: one review, at title level, for this profile.
 *
 * [parentId] is the app's own id spelling and [tmdbId] its resolved twin - both
 * handed to `idsFor` unchanged, so the id grammar stays in one place.
 * [mediaType] is the store's normalized type, which picks the `movie` or `show`
 * side of the body. [text] is the viewer's own text, unedited.
 */
internal suspend fun TraktRepository.submitCommentImpl(
    parentId: String,
    tmdbId: Int?,
    mediaType: String,
    text: String,
    spoiler: Boolean
): TraktCommentOutcome {
    if (!isConfigured()) return TraktCommentOutcome.Paused
    val token = validAccessToken() ?: return TraktCommentOutcome.Paused

    val ids = idsFor(parentId, tmdbId)
    if (ids.imdb == null && ids.tmdb == null) return TraktCommentOutcome.NoIds

    if (!guard.tryAcquire()) return TraktCommentOutcome.Paused

    val media = TraktMediaEntry(ids = ids)
    val isMovie = mediaType.trim().lowercase() == "movie"
    val body = TraktPostCommentRequest(
        comment = text,
        spoiler = spoiler,
        movie = if (isMovie) media else null,
        show = if (isMovie) null else media
    )

    val response = runCatchingCancellable {
        api.postComment(authorization = "Bearer $token", body = body)
    }.getOrNull() ?: return TraktCommentOutcome.NoAnswer

    noteRetryAfter(response)

    return when {
        response.code() == 429 -> TraktCommentOutcome.Paused
        response.code() == 401 || response.code() == 403 -> TraktCommentOutcome.Auth
        response.isSuccessful -> TraktCommentOutcome.Landed(response.body())
        // A 4xx that is neither auth nor a pause is Trakt refusing this text -
        // the one case whose server message is worth showing verbatim.
        response.code() in 400..499 -> {
            val message = errorText(response)
            Log.e(TAG, "comment rejected code=${response.code()} body=$message")
            TraktCommentOutcome.Rejected(message.takeIf { it != NONE })
        }
        else -> {
            Log.e(TAG, "comment failed code=${response.code()} body=${errorText(response)}")
            TraktCommentOutcome.NoAnswer
        }
    }
}

private const val TAG = "TRAKT_COMMENTS"

/** The stand-in the log lines print when Trakt sent no body at all. */
private const val NONE = "none"

/** Trakt's error body, which Retrofit does not parse for a non-2xx. */
private fun errorText(response: retrofit2.Response<*>): String = try {
    response.errorBody()?.string()?.take(200) ?: NONE
} catch (e: Exception) {
    "unreadable: ${e.message}"
}
