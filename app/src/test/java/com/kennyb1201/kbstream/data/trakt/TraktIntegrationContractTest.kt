package com.kennyb1201.kbstream.data.trakt

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring promises of phases B-E1, read out of the sources they live in.
 *
 * Each phase is a small additive insertion at an existing seam (three players,
 * Home's watched union, the KB loader, the Detail review rail), and an
 * insertion is exactly what a later refactor can drop without a compiler
 * complaint. These assertions name the seam and the call.
 */
class TraktIntegrationContractTest {

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun main(relative: String): String = File(mainRoot(), relative).readText()

    private val playerPaths = listOf(
        "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
        "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt",
        "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt"
    )

    @Test
    fun `all three players scrobble and record completion on Trakt`() {
        playerPaths.forEach { path ->
            val src = main(path)

            assertTrue("$path scrobbles to Trakt", src.contains("scrobbleTrakt("))
            assertTrue("$path records completion on Trakt", src.contains("syncCompletionToTrakt("))
            assertTrue(
                "$path guards on the client id and the profile's token",
                src.contains("trakt.isConfigured()") && src.contains("trakt.hasToken()")
            )
            assertTrue(
                "$path holds the one TraktRepository, injected - lookups inside it " +
                    "still resolve the active profile's token at fire time",
                src.contains("@Inject lateinit var traktRepository: TraktRepository")
            )
        }
    }

    @Test
    fun `Home unions every tracker's watched episodes`() {
        val src = main("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

        assertTrue("Trakt is read", src.contains("traktCompletedEpisodes"))
        assertTrue(
            "and is one term of the single union every downstream rule reads",
            src.contains("val trackerCompletedEpisodes =") &&
                src.contains("traktCompletedEpisodes +")
        )
        assertTrue(
            "a failed read is distinguished from nothing watched",
            src.contains("traktRepository.isConfigured()") &&
                src.contains("trackerReadFailed = true")
        )
    }

    @Test
    fun `the watched badges read Trakt's snapshot on the shared cadence`() {
        val src = main("com/kennyb1201/kbstream/data/watched/WatchedStatusRepository.kt")

        assertTrue("the refresh exists", src.contains("refreshTraktSetsIfNeeded("))
        assertTrue("it is called from preload", src.contains("refreshTraktSetsIfNeeded(\n"))
        assertTrue("movie badges read it", src.contains("remoteSnapshot.traktMovieKeys"))
        assertTrue("show badges read it", src.contains("remoteSnapshot.traktStartedShowKeys"))
        assertTrue(
            "it is cleared with the other remote sets",
            src.contains("traktFetchedAt =\n                    0L")
        )
        val markDrain = main("com/kennyb1201/kbstream/data/trackers/PendingTrackerMarksDrain.kt")
        assertTrue(
            "marks park before push and deliver through the mark drain",
            src.contains("PendingTrackerMarksDrain.parkAndDeliver(") &&
                markDrain.contains("pushWatchedMovie(")
        )
        assertTrue("unmarks remove", src.contains("removeWatchedMovie("))
    }

    @Test
    fun `KB trakt list sources are no longer dead`() {
        val src = main("com/kennyb1201/kbstream/data/kb/KBContentLoader.kt")

        assertTrue("the provider is routed", src.contains("\"trakt\" -> loadTraktSource("))
        assertTrue(
            "the list is read through the connected account",
            src.contains("traktRepository.listItems(")
        )
        assertTrue(
            "the source's own addressing fields are parsed",
            src.contains("TraktListRefParser.fromSource(")
        )
    }

    @Test
    fun `KB catalog sources page to the end instead of truncating`() {
        val kb = main("com/kennyb1201/kbstream/data/kb/KBContentLoader.kt")
        val repo = main("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")

        assertFalse("the 40-row cap is gone", kb.contains("MAX_ITEMS_PER_SOURCE"))
        assertTrue("add-on catalogs are paged", kb.contains("loadAllAddonPages("))
        assertTrue(
            "the add-on walk ends on an empty page",
            kb.contains("if (page.isEmpty()) break")
        )
        assertTrue("Trakt list reads walk every page", repo.contains("readAllPages {"))
        assertTrue(
            "using Trakt's own page count",
            repo.contains("X-Pagination-Page-Count")
        )
        assertTrue(
            "and stopping when a page adds nothing (an ignored page param)",
            repo.contains("if (added == 0) break")
        )
    }

    @Test
    fun `Detail merges Trakt comments into the review rail`() {
        val enrichment = main("com/kennyb1201/kbstream/ui/detail/DetailRatingEnrichment.kt")
        val vm = main("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")

        assertTrue(
            "the read is wired",
            enrichment.contains("fun traktComments(") &&
                enrichment.contains("vm.traktRepository.commentsFor(")
        )
        assertTrue("the load calls it", vm.contains("DetailRatingEnrichment.traktComments(this, normalizedType)"))
        assertTrue("and merges rather than replaces", vm.contains("internal fun addAllReviews("))
        assertTrue(
            "the episode list unions Trakt's watched state too",
            vm.contains("traktWatchedEpisodes")
        )
        assertTrue(
            "spoiler-flagged comments stay flagged",
            enrichment.contains("spoiler = spoiler")
        )
    }

    // ── E2 (spec 2026-11-29): the review rail can post ─────────────────

    private val api = "com/kennyb1201/kbstream/data/trakt/TraktApiService.kt"
    private val models = "com/kennyb1201/kbstream/data/trakt/TraktModels.kt"
    private val writes = "com/kennyb1201/kbstream/data/trakt/TraktCommentWrites.kt"
    private val enrichment = "com/kennyb1201/kbstream/ui/detail/DetailRatingEnrichment.kt"
    private val detailVm = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
    private val detailTv = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    private val detailPhone = "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt"
    private val compose = "com/kennyb1201/kbstream/ui/detail/TraktReviewCompose.kt"

    @Test
    fun `the comments surface grew exactly one POST beside its GET`() {
        val src = main(api)

        assertTrue("the write exists", src.contains("@POST(\"comments\")"))
        assertTrue("and takes the request model", src.contains("body: TraktPostCommentRequest"))
        assertTrue(
            "it is OAuth: the user token travels explicitly, like every other write",
            src.contains("@Header(\"Authorization\") authorization: String")
        )
        assertEquals(
            "one comment endpoint was added, not a family of them",
            1,
            Regex("@POST\\(\"comments").findAll(src).count()
        )
        // Out of scope by spec: editing, deleting, replying.
        assertFalse(src.contains("@PUT(\"comments"))
        assertFalse(src.contains("@DELETE(\"comments"))
        assertFalse(src.contains("comments/{id}/replies"))
    }

    @Test
    fun `the request is a review, addressed by ids, with nothing social`() {
        val src = main(models)
        val body = src.substringAfter("data class TraktPostCommentRequest(")
            .substringBefore("\n)")

        assertTrue("the text", body.contains("@Json(name = \"comment\") val comment: String"))
        assertTrue(
            "the surface is the REVIEWS rail, so a post is a review",
            body.contains("@Json(name = \"review\") val review: Boolean = true")
        )
        assertTrue("the spoiler toggle travels", body.contains("@Json(name = \"spoiler\")"))
        assertTrue("a movie body", body.contains("@Json(name = \"movie\")"))
        assertTrue("and a show body", body.contains("@Json(name = \"show\")"))
        assertTrue(
            "both reuse the shared media/id model, as the ratings body does",
            body.contains("TraktMediaEntry?") && !src.contains("data class TraktCommentMedia")
        )
        assertFalse(
            "no social posting: the field is absent, not false",
            body.contains("sharing")
        )
    }

    @Test
    fun `the post leg runs the ratings order and reports Trakt's refusal`() {
        val src = main(writes)
        val body = src.substringAfter("internal suspend fun TraktRepository.submitCommentImpl(")

        val tokenAt = body.indexOf("validAccessToken(")
        val idsAt = body.indexOf("idsFor(")
        val guardAt = body.indexOf("guard.tryAcquire()")
        val callAt = body.indexOf("api.postComment(")
        val noteAt = body.indexOf("noteRetryAfter(response)")

        assertTrue("the token is refreshed first", tokenAt in 0 until idsAt)
        assertTrue("the ids are resolved before the budget is spent", idsAt in 0 until guardAt)
        assertTrue("the budget is asked before the call", guardAt in 0 until callAt)
        assertTrue("and every answer is noted for a 429 park", noteAt > callAt)

        assertTrue(
            "a title with no usable id is refused locally, before any request",
            body.contains("ids.imdb == null && ids.tmdb == null") &&
                body.indexOf("ids.imdb == null") < callAt
        )
        assertTrue(
            "the body is a review with one media side",
            body.contains("movie = if (isMovie) media else null") &&
                body.contains("show = if (isMovie) null else media")
        )
        assertTrue("401/403 is the grant, not a refusal", src.contains("TraktCommentOutcome.Auth"))
        assertTrue(
            "a refused text carries the server's own message",
            src.contains("data class Rejected") && src.contains("response.code() in 400..499")
        )
        assertFalse(
            "nothing is queued: a review is the viewer's text, not a replayable signal",
            src.contains("TasteRatingQueue") || Regex("enqueue\\s*\\(").containsMatchIn(src)
        )
        assertTrue(
            "and the floor is the client's, so Trakt never has to refuse a short one",
            src.contains("internal const val TRAKT_REVIEW_MIN_WORDS = 5") &&
                src.contains("internal fun traktReviewLongEnough(")
        )
        assertTrue(
            "no Trakt id lookup: the POST body is addressed by imdb/tmdb",
            !body.contains("searchById")
        )
    }

    @Test
    fun `Detail posts through the write leg and re-reads the rail`() {
        val src = main(enrichment)
        val post = src.substringAfter("suspend fun postTraktReview(")
            .substringBefore("fun extraReviews(")

        assertTrue("the repository write is the call", post.contains("submitCommentImpl("))
        assertTrue("it posts at title level, from this screen's own ids", post.contains("mediaType = normalizedType"))
        assertTrue("a landed post is inserted at once", post.contains("prependTraktReview("))
        assertTrue(
            "and then the read leg runs again, so the rail settles on the server's list",
            post.indexOf("prependTraktReview(") < post.indexOf("traktComments(vm, normalizedType)")
        )
        assertTrue(
            "the optimistic row uses the read leg's id form, so the re-read de-dupes it",
            src.contains("id = \"trakt:\$id\"")
        )
        assertTrue(
            "a failure is returned, never swallowed",
            post.contains("return outcome") && !post.contains("emptyList()")
        )
    }

    @Test
    fun `the optimistic row publishes through the rail's only writer`() {
        val src = main(detailVm)

        assertTrue("the prepend exists", src.contains("internal fun prependTraktReview("))
        assertTrue(
            "it prepends to the Trakt source instead of replacing it",
            src.contains("traktReviewsSource = (listOf(review) + traktReviewsSource)")
        )
        assertTrue(
            "reading the leg replaces its own answer",
            src.contains("traktReviewsSource = extra")
        )
        assertEquals(
            "and the combined list stays the flow's only writer",
            1,
            src.replace(Regex("\\s+"), "").split("_allReviews.value=mergeReviewSources(").size - 1
        )
        assertFalse(
            "E1's read-only posture is retired for comments, kept for the watched union",
            src.contains("Trakt is read-only on this screen (comments and the watched union)")
        )
    }

    @Test
    fun `the entry point exists with an empty rail and is honest when disconnected`() {
        val tv = main(detailTv)
        val phone = main(detailPhone)

        assertTrue(
            "TV: the reviews row is present for every title, not only reviewed ones",
            tv.contains("hasReviewsRow = true") &&
                !tv.contains("if (activeTab == DetailTab.REVIEWS && reviews.isNotEmpty())")
        )
        assertTrue("TV: the rail carries the entry point", tv.contains("TraktReviewTile("))
        assertTrue(
            "phone: the reviews section carries the entry point, so it renders " +
                "whether or not the rail has rows",
            phone.contains("item(key = \"reviews\")") &&
                phone.substringAfter("item(key = \"reviews\")").contains("TraktReviewTile(")
        )

        listOf(tv, phone).forEach { src ->
            assertTrue(
                "the tile asks whether this profile can post",
                src.contains("composeConnected") && src.contains("hasToken()")
            )
            assertTrue(
                "connected opens the composer...",
                src.contains("if (composeConnected)") && src.contains("composeReview = true")
            )
            assertTrue(
                "...and disconnected opens the connect page instead",
                src.contains("onOpenTrakt()")
            )
        }
        assertTrue(
            "the page threads the connect page out to the shell",
            tv.contains("onOpenTrakt: () -> Unit") &&
                main("com/kennyb1201/kbstream/MainActivity.kt")
                    .contains("screen = Screen.Trakt(returnTo = current)")
        )
    }

    @Test
    fun `the composer is one shared dialog on the plates the app already has`() {
        val src = main(compose)

        assertTrue(src.contains("internal fun TraktReviewCompose("))
        assertTrue(
            "the field is the Settings dialog field, not a new input",
            src.contains("AnimeDialogField(") && src.contains("multiline = true")
        )
        assertTrue(
            "TV takes the caret in the review when it opens",
            src.contains("fieldFocus.requestFocus()")
        )
        assertTrue(
            "Post is gated by the floor and by the post in flight",
            src.contains("val enough = traktReviewLongEnough(text)") &&
                src.contains("enabled = enough && !pending")
        )
        assertTrue(
            "the failure line is one function, so every case has copy",
            src.contains("internal fun traktReviewErrorCopy(")
        )
        assertTrue(
            "and only AUTH adds the reconnect action",
            src.contains("if (error is TraktCommentOutcome.Auth)")
        )
        assertTrue(
            "the tile says which of the two it is",
            src.contains("R.string.trakt_review_tile_write_tv") &&
                src.contains("R.string.trakt_review_tile_connect_tv")
        )
    }

    @Test
    fun `the word floor is the client's, counted the way the composer does`() {
        // Trakt rejects a short comment; the composer must never let one be
        // sent, and the count is the one its hint prints.
        assertEquals(0, traktReviewWordCount("   "))
        assertEquals(4, traktReviewWordCount("one two three four"))
        assertFalse(traktReviewLongEnough("one two three four"))
        assertTrue(traktReviewLongEnough("one two three four five"))
        assertTrue(traktReviewLongEnough("  padded\n\ntext with five words "))
    }

    @Test
    fun `no phase ships a client secret`() {
        val models = main("com/kennyb1201/kbstream/data/trakt/TraktModels.kt")
        val repo = main("com/kennyb1201/kbstream/data/trakt/TraktRepository.kt")

        assertFalse(models.contains("@Json(name = \"client_secret\")"))
        assertFalse(models.contains("val clientSecret"))
        assertFalse(repo.contains("clientSecret"))
    }
}
