package com.kennyb1201.kbstream.ui.detail

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.kennyb1201.kbstream.data.mdblist.MdbListClient
import com.kennyb1201.kbstream.data.mdblist.MdbListRatingsCache
import com.kennyb1201.kbstream.data.reporting.Redaction
import com.kennyb1201.kbstream.data.runCatchingCancellable
import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import com.kennyb1201.kbstream.data.tmdb.TmdbReview
import com.kennyb1201.kbstream.data.trakt.TraktComment
import com.kennyb1201.kbstream.data.trakt.TraktCommentOutcome
import com.kennyb1201.kbstream.data.trakt.submitCommentImpl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Background enrichment for the Detail screen: MDBList audience ratings and
 * the full (multi-source) review list.
 *
 * Split out of [DetailViewModel] (a 2,000-line class that had grown past the
 * size where a single file stayed editable). Both entry points are
 * fire-and-forget by design: they publish into the view model's state flows as
 * results land and never block the detail UI, and every failure degrades to
 * "no extra data" rather than an error.
 */
private const val REVIEW_RAIL_MAX_PAGE = 3

internal object DetailRatingEnrichment {

    /**
     * Bounds the concurrent review-page reads in [extraReviews]. Review pages
     * are independent, so fetching them one at a time was up to 29 serial TMDB
     * round trips before a heavily-reviewed title's row could finish; four at a
     * time removes most of that wait without a burst the API would notice (the
     * same bounded fan-out shape HomeViewModel uses).
     */
    private val reviewPagesSemaphore = Semaphore(permits = 4)

    /** The one key resolver: pasted key, or the gated shared built-in fallback. */
    private fun mdbListApiKey(vm: DetailViewModel): String = runCatching {
        com.kennyb1201.kbstream.data.mdblist.MdbListClient.apiKey(vm.getApplication())
    }.getOrDefault("")

    fun ratings(vm: DetailViewModel, normalizedType: String) {
        if (vm.kidsBlocked.value) return
        val key = mdbListApiKey(vm)
        if (key.isBlank()) {
            Log.i(
                "KBStream",
                "MDBList ratings skipped: no API key (add one in Settings or MDBLIST_API_KEY build field)"
            )
            return
        }
        // A5: like every sibling leg, capture the title this request is for and
        // never publish a slow answer onto a different (or kids-blocked) page.
        val requestParentId = vm.imdbId
        vm.viewModelScope.launch {
            if (vm.imdbId != requestParentId || vm.kidsBlocked.value) return@launch
            val meta = vm.meta.value
            val rawId = meta?.id ?: vm.imdbId
            val tmdbId = vm.tmdbDetail.value?.id?.takeIf { it > 0 }
            val resolved = rawId.takeIf { it.startsWith("tt") }
                ?: tmdbId?.let {
                    vm.tmdbRepository.resolveImdbId(it, normalizedType).orEmpty()
                }.orEmpty()
            // The media route is id-based, so a TMDB id is a perfectly good
            // key (provider "tmdb") — an unresolvable IMDb id used to be the
            // end of the ratings row for that title even though TMDB had
            // already handed us the id it needs.
            val queryId = resolved.takeIf { it.startsWith("tt") }
                ?: tmdbId?.toString()
            if (queryId == null) {
                Log.i(
                    "KBStream",
                    "MDBList ratings skipped: no imdb id and no tmdb id (raw=$rawId)"
                )
                return@launch
            }
            Log.d("KBStream", "MDBList ratings query id=$queryId ($normalizedType)")
            // A rated title keeps its strip while the live answer is in flight
            // (spec 2026-12-06, see [MdbListRatingsCache]). The load's own seed
            // used the route id; this covers a route id the fetch resolved to a
            // different spelling than the page opened with.
            MdbListRatingsCache.lookup(queryId, normalizedType)?.let { cached ->
                if (vm.imdbId == requestParentId && !vm.kidsBlocked.value) {
                    vm.setMdbListRatings(cached)
                }
            }
            val ratings = MdbListClient.fetchRatings(queryId, normalizedType, key)
            if (vm.imdbId != requestParentId || vm.kidsBlocked.value) return@launch
            if (ratings == null) {
                // A5: a failed request keeps the seeded/known strip instead of
                // publishing a null over it and collapsing to TMDB fallback.
                Log.i(
                    "KBStream",
                    "MDBList ratings failed for $queryId ($normalizedType) — keeping cached strip"
                )
                return@launch
            }
            // Stored under both spellings the next visit can open with: the id
            // the fetch resolved and the one the card/route held. Either one then
            // hits on the first frame, whichever way the title is reached.
            MdbListRatingsCache.remember(queryId, normalizedType, ratings)
            MdbListRatingsCache.remember(rawId, normalizedType, ratings)
            if (ratings.hasAny) {
                vm.setMdbListRatings(ratings)
            } else {
                Log.i(
                    "KBStream",
                    "MDBList ratings empty for $queryId ($normalizedType) — " +
                        "title may not be rated on mdblist.com"
                )
            }
        }
    }

    /**
     * Awards text from OMDB, published into the view model's `awards` flow.
     *
     * Fire-and-forget like [ratings]: it owns its own [DetailViewModel.viewModelScope]
     * launch and is never awaited by the detail load, so a slow or unreachable
     * OMDB cannot delay the screen's first paint — the fact row simply
     * recomposes if and when an answer arrives.
     *
     * The IMDb id comes from the route id when it is already a tt-id (the
     * addon meta carries one for most movies/series) and otherwise from TMDB's
     * external-ids lookup, which [ratings] has usually already resolved and
     * cached by the time this runs.
     */
    fun awards(vm: DetailViewModel, normalizedType: String) {
        if (vm.kidsBlocked.value) return
        val rawId = vm.meta.value?.id ?: vm.imdbId
        val tmdbId = vm.tmdbDetail.value?.id?.takeIf { it > 0 }
        // Captured before the launch: a later load for a different title
        // retargets vm.imdbId, and this answer must not land under it.
        val requestParentId = vm.imdbId

        vm.viewModelScope.launch {
            val imdbId = rawId.takeIf { it.startsWith("tt") }
                ?: tmdbId?.let { id ->
                    runCatchingCancellable { vm.tmdbRepository.resolveImdbId(id, normalizedType) }
                        .getOrNull()
                }
            if (imdbId.isNullOrBlank()) return@launch

            val awards = vm.omdbRepository.awardsFor(imdbId)
            if (vm.imdbId != requestParentId || vm.kidsBlocked.value) return@launch
            vm.setAwards(awards)
        }
    }

    /**
     * Trakt comments, appended to the same review rail as TMDB's.
     *
     * The READ half only - posting is [postTraktReview]. Sorted by likes, and
     * silent on every failure: a tracker outage must not cost the page its
     * reviews. The IMDb id is preferred because Trakt's comments path accepts it
     * directly; a TMDB-only title is resolved by the repository.
     */
    fun traktComments(vm: DetailViewModel, normalizedType: String) {
        // B1: a kids profile issues zero review requests and spends no Trakt token.
        if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return
        val rawId = vm.meta.value?.id ?: vm.imdbId
        val tmdbId = vm.tmdbDetail.value?.id?.takeIf { it > 0 }
        // Captured before the launch: a later load for a different title
        // retargets vm.imdbId, and this answer must not land under it.
        val requestParentId = vm.imdbId
        val isMovie = normalizedType.lowercase() == "movie"
        vm.traktReviewLoading()

        vm.viewModelScope.launch {
            if (!vm.traktRepository.isConfigured() || !vm.traktRepository.hasToken()) {
                vm.noteTraktReviewsEmpty("no-token")
                if (vm.imdbId == requestParentId) vm.traktReviewLoaded()
                return@launch
            }
            val imdbId = rawId.takeIf { it.startsWith("tt") }
                ?: tmdbId?.let { id ->
                    runCatchingCancellable {
                        vm.tmdbRepository.resolveImdbId(id, normalizedType)
                    }.getOrNull()
                }
            val commentsResult = runCatchingCancellable {
                vm.traktRepository.commentsFor(
                    tmdbId = tmdbId,
                    imdbId = imdbId,
                    isMovie = isMovie
                )
            }
            val comments = commentsResult.getOrNull().orEmpty()

            // Every silent exit says why (spec 2026-11-22, F3): a paste that
            // shows neither comments nor a reason cannot tell a disconnected
            // account from a title nobody commented on.
            // The retarget check comes FIRST: a stale answer's "empty" says
            // nothing about the title now on screen, so it must not be recorded
            // as that title's Trakt result.
            if (vm.imdbId != requestParentId) {
                vm.noteTraktReviewsEmpty("guard")
                return@launch
            }
            if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return@launch
            if (commentsResult.isFailure) {
                vm.traktReviewFailed()
            }
            if (comments.isEmpty()) {
                val reason = commentsResult.exceptionOrNull()?.let { error ->
                    // Redacted and capped: this line goes into a paste, and an
                    // error body can carry a URL or a token-shaped string.
                    "error:" + Redaction.text(error.message)
                        .ifBlank { error.javaClass.simpleName }
                        .take(60)
                } ?: "none"
                vm.noteTraktReviewsEmpty(reason)
                if (commentsResult.isSuccess) vm.traktReviewLoaded()
                return@launch
            }
            val ownSlug = runCatching { vm.traktRepository.accountSlug() }.getOrNull()
            vm.addAllReviews(comments.map { comment ->
                comment.toTmdbReview(ownSlug = ownSlug)
            })
        }
    }

    /**
     * The comment as a rail row: id `"trakt:<id>"`, so a re-read de-dupes the
     * same comment instead of doubling it.
     *
     * [fallbackAuthor] is the write leg's addition: a fresh 201 carries no
     * `user` object, and the viewer reading their own review would rather see
     * their account than "Trakt user" until the re-read returns the server's
     * copy. The read leg passes nothing, so its rows are untouched.
     */
    private fun TraktComment.toTmdbReview(
        fallbackAuthor: String? = null,
        ownSlug: String? = null
    ): TmdbReview {
        val authorName = user?.name?.takeIf { it.isNotBlank() }
            ?: user?.username?.takeIf { it.isNotBlank() }
            ?: fallbackAuthor?.takeIf { it.isNotBlank() }
            ?: "Trakt user"
        val username = user?.username?.takeIf { it.isNotBlank() }
        val own = ownSlug?.let { slug ->
            slug.equals(username, ignoreCase = true) ||
                slug.equals(authorName, ignoreCase = true)
        } == true
        val body = comment.orEmpty()
        return TmdbReview(
            id = "trakt:$id",
            author = authorName,
            content = body,
            createdAt = createdAt,
            spoiler = spoiler,
            likes = likes,
            replies = replies,
            sources = listOf("Trakt"),
            own = own,
            detectedLanguage = ReviewLanguageRules.detectLanguage(body)
        )
    }

    /**
     * The viewer's review, posted to Trakt (spec 2026-11-29, E2).
     *
     * The write twin of [traktComments], on the same screen, with the same
     * title identity read the same way: this object already owns the Trakt
     * comment operations for Detail, so the post lives beside the read instead
     * of becoming a ViewModel method.
     *
     * On a landed post, two steps in order:
     *
     *  1. the optimistic row, through [DetailViewModel.prependTraktReview] -
     *     the rail shows the review on the press, not after a round trip;
     *  2. [traktComments] again - the same leg that loaded the rail, so the
     *     source ends up holding the SERVER's copy and order. Its own retarget
     *     guard drops the answer if the viewer has moved to another title
     *     meanwhile.
     *
     * Every failure is RETURNED, never swallowed: this is a post the viewer
     * asked for, and the composer has to say what happened.
     */
    suspend fun postTraktReview(
        vm: DetailViewModel,
        normalizedType: String,
        text: String,
        spoiler: Boolean
    ): TraktCommentOutcome {
        val rawId = vm.meta.value?.id ?: vm.imdbId
        val tmdbId = vm.tmdbDetail.value?.id?.takeIf { it > 0 }
        val requestParentId = vm.imdbId
        val requestProfileKey = vm.currentProfileKey()
        // B1/B3: no public post door on a kids profile, and never from a
        // kids-blocked page.
        if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) {
            return TraktCommentOutcome.Rejected(null)
        }
        // No IMDb resolution: POST takes the media object, and `idsFor` reads
        // every spelling the app holds (`tt…`, `tmdb:<n>`, a bare TMDB id).
        val parentId = rawId.trim().takeIf { it.isNotBlank() }
            ?: tmdbId?.let { id -> "tmdb:$id" }
            ?: ""

        val outcome = vm.traktRepository.submitCommentImpl(
            parentId = parentId,
            tmdbId = tmdbId,
            mediaType = normalizedType,
            text = text,
            spoiler = spoiler
        )

        if (outcome !is TraktCommentOutcome.Landed) {
            Log.w("KBStream", "Trakt review not posted: ${outcome::class.simpleName}")
            return outcome
        }

        // A6: completion acts only on the title it was sent from. A retargeted
        // page never gets the optimistic row and never clears a kids state.
        if (vm.imdbId != requestParentId ||
            vm.currentProfileKey() != requestProfileKey ||
            vm.kidsCeiling.value != null ||
            vm.kidsBlocked.value
        ) {
            return outcome
        }

        outcome.comment?.let { posted ->
            vm.prependTraktReview(
                posted.toTmdbReview(fallbackAuthor = vm.traktRepository.accountSlug())
            )
        }

        // Refresh the leg so the rail settles on the server's list and order.
        if (vm.imdbId == requestParentId) traktComments(vm, normalizedType)
        return outcome
    }

    /**
     * Reviews beyond the first page. TMDB's detail payload bundles only page
     * 1 of reviews (often just a handful); the standalone endpoint paginates
     * the full list. Fetch pages 2..totalPages (bounded) in the background
     * and merge, de-duped, after the bundled page so the UI paints
     * immediately. Everything fails soft: reviews must never block the detail
     * UI.
     */
    fun extraReviews(vm: DetailViewModel, normalizedType: String) {
        // B1: a kids profile never spends network on review pages it hides.
        if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return
        val detail = vm.tmdbDetail.value
        val tmdbId = detail?.id?.takeIf { it > 0 }
        if (detail == null || tmdbId == null) {
            vm.tmdbReviewLoaded(empty = true)
            return
        }
        val bundled = detail.reviews?.results.orEmpty()
        // F2 (spec 2026-11-22): the same retarget guard [traktComments] already
        // carries. Without it a slow page fetch for the title the viewer just
        // left published its pages under whatever title is on screen now.
        val requestParentId = vm.imdbId
        // A1: one explicit review language for every page this leg requests.
        val reviewLanguage = TmdbLanguage.reviewLanguage()
        vm.tmdbReviewLoading()

        vm.viewModelScope.launch {
            val extras = mutableListOf<TmdbReview>()
            var lastPage = detail.reviews?.totalPages ?: 1
            var totalResults = detail.reviews?.totalResults
            var fallbackBundled: List<TmdbReview> = emptyList()

            // A1/G2: every page asks explicitly - app language normally, en-US
            // English/Auto. Page 1 arrives bundled from the detail call above
            // using the same review language profile.
            val second = vm.tmdbRepository.getReviews(tmdbId, normalizedType, 2, reviewLanguage)
            if (second == null || second.results.isEmpty()) {
                if (second?.results != null) {
                    lastPage = second.totalPages ?: 1
                    totalResults = second.totalResults ?: totalResults
                }
            } else {
                lastPage = second.totalPages ?: 2
                totalResults = second.totalResults ?: totalResults
                extras += second.results
            }

            if (lastPage > 2) {
                // D1: first paint loads up to 60 TMDB reviews (pages 1-3);
                // load-more fetches past this with per-source cursors.
                val maxPage = minOf(lastPage, REVIEW_RAIL_MAX_PAGE)
                val pages = coroutineScope {
                    (3..maxPage).map { page ->
                        async {
                            reviewPagesSemaphore.withPermit {
                                vm.tmdbRepository.getReviews(
                                    tmdbId,
                                    normalizedType,
                                    page,
                                    reviewLanguage
                                )?.results.orEmpty()
                            }
                        }
                    }.awaitAll()
                }
                pages.forEach { pageResults ->
                    if (pageResults.isNotEmpty()) extras += pageResults
                }
            }

            // G2: an empty app-language result falls back to English, and
            // every fallback row carries the language so the rail labels it.
            // A3: only a non-English app language has an English fallback.
            if (
                bundled.isEmpty() && extras.isEmpty() &&
                reviewLanguage != TmdbLanguage.ENGLISH_REVIEW_LANGUAGE
            ) {
                val enFirst = vm.tmdbRepository.getReviews(tmdbId, normalizedType, 1, "en-US")
                val firstRows = enFirst?.results.orEmpty().map {
                    it.copy(language = "en", detectedLanguage = "en")
                }
                if (firstRows.isNotEmpty()) {
                    fallbackBundled = firstRows
                    lastPage = enFirst?.totalPages ?: 1
                    totalResults = enFirst?.totalResults ?: totalResults
                    val enSecond = if (lastPage >= 2) {
                        vm.tmdbRepository.getReviews(tmdbId, normalizedType, 2, "en-US")
                    } else {
                        null
                    }
                    if (enSecond != null) {
                        lastPage = enSecond.totalPages ?: lastPage
                        totalResults = enSecond.totalResults ?: totalResults
                        extras += enSecond.results.map {
                            it.copy(language = "en", detectedLanguage = "en")
                        }
                    }
                    if (lastPage > 2) {
                        val maxPage = minOf(lastPage, REVIEW_RAIL_MAX_PAGE)
                        val pages = coroutineScope {
                            (3..maxPage).map { page ->
                                async {
                                    reviewPagesSemaphore.withPermit {
                                        vm.tmdbRepository.getReviews(
                                            tmdbId,
                                            normalizedType,
                                            page,
                                            "en-US"
                                        )?.results.orEmpty()
                                    }
                                }
                            }.awaitAll()
                        }
                        pages.forEach { pageResults ->
                            if (pageResults.isNotEmpty()) {
                                extras += pageResults.map {
                                    it.copy(language = "en", detectedLanguage = "en")
                                }
                            }
                        }
                    }
                }
            }

            // Publish the pages so the row grows as fast as the network
            // allows - but only onto the title this read was started for.
            if (vm.imdbId != requestParentId) return@launch
            if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return@launch
            if (second == null && bundled.isEmpty() && fallbackBundled.isEmpty()) {
                vm.tmdbReviewFailed()
                vm.setAllReviews(emptyList(), totalResults)
                return@launch
            }
            vm.setTmdbReviewPageInfo(
                page = minOf(lastPage, REVIEW_RAIL_MAX_PAGE),
                totalPages = lastPage,
                totalResults = totalResults
            )
            val base = if (fallbackBundled.isNotEmpty()) fallbackBundled else bundled
            vm.setAllReviews((base + extras).distinctBy { it.id }, totalResults)
        }
    }

    /** D1: one more TMDB page past the first 60, cursor-addressable. */
    fun moreReviews(vm: DetailViewModel, normalizedType: String, page: Int) {
        if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return
        val detail = vm.tmdbDetail.value ?: return
        val tmdbId = detail.id.takeIf { it > 0 } ?: return
        val requestParentId = vm.imdbId
        vm.viewModelScope.launch {
            val englishFallback = vm.tmdbReviewsEnglishFallbackActive()
            // A1: load-more sends the explicit review language on its page too.
            val reviewLanguage = if (englishFallback) {
                TmdbLanguage.ENGLISH_REVIEW_LANGUAGE
            } else {
                TmdbLanguage.reviewLanguage()
            }
            val result = reviewPagesSemaphore.withPermit {
                vm.tmdbRepository.getReviews(
                    tmdbId,
                    normalizedType,
                    page,
                    reviewLanguage
                )
            }
            if (vm.imdbId != requestParentId) return@launch
            if (vm.kidsCeiling.value != null || vm.kidsBlocked.value) return@launch
            if (result == null) {
                vm.tmdbReviewFailed()
                return@launch
            }
            vm.setTmdbReviewPageInfo(
                page = page,
                totalPages = result.totalPages ?: page,
                totalResults = result.totalResults
            )
            vm.appendTmdbReviews(
                if (englishFallback) {
                    result.results.map {
                        it.copy(language = "en", detectedLanguage = "en")
                    }
                } else {
                    result.results
                }
            )
        }
    }

}
