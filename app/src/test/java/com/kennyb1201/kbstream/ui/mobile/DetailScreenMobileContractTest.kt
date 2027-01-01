package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Detail half of Phase 2's screen rule: one `FormFactor` branch in the TV
 * file, the phone layout in a new tv-free file, and the same
 * `DetailViewModel` behind both.
 *
 * Pinned here because a JVM test cannot compose either layout (no
 * compose-ui-test harness in this module): the dispatch, the page's own load,
 * the tactile widget layer, the ViewModel reads that carry watched and resume
 * state, the two play paths, and each finished surface at its contract level.
 */
class DetailScreenMobileContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    private fun detailScreen(): String =
        source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")

    private fun mobileDetail(): String =
        source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")

    private fun details(): String =
        source("com/kennyb1201/kbstream/ui/detail/DetailTrailerLaunch.kt")

    @Test
    fun `a refused identity walks the identity ladder, not the ordinary retry`() {
        val detail = mobileDetail()
        assertTrue(
            "the refusal asks the identity-shaped planner first",
            detail.contains("val refusal = heroTrailerIdentityRefusal(") &&
                detail.contains("if (refusal.exhausted) {")
        )
        assertTrue(
            "and an exhausted ladder BLOCKS the video for the session, so a later " +
                "re-arm cannot re-sign the class that just refused",
            detail.contains("TrailerPlayerLauncher.markIdentityBlocked(key)")
        )
        assertTrue(
            "the refusal is routed as an identity death, not an ordinary one",
            detail.contains(
                "onTrailerRefused = { positionMs, durationMs -> " +
                    "requestTrailerRetry(positionMs, durationMs, identity = true) }"
            )
        )
        assertTrue(
            "and its death line uses the resolve kind the TV hero records, not the " +
                "dead source's",
            detail.contains(
                "val deadKind = if (identity) PoTokenTrace.resolveKind() else " +
                    "source?.deathKind()"
            )
        )
        assertTrue(
            "that kind is read ONCE and used by both the first write and the retry " +
                "record, so the two cannot drift",
            detail.contains("kind = deadKind,") &&
                detail.contains("deadKind = deadKind,")
        )
        assertTrue(
            "and the retry the death asks for carries its itag and chunk range, " +
                "because the answer knows only the REPLACEMENT",
            detail.contains("itag = deadItag,") &&
                detail.contains("deadItag = deadItag,") &&
                detail.contains("deadChunkOffsetBytes = chunk?.offsetBytes,") &&
                detail.contains("deadChunkTotalBytes = streamBytes")
        )
        assertTrue(
            "so both overwrites of this line close it with the dying facts",
            detail.contains("kind = pending.deadKind,") &&
                detail.contains("itag = pending.deadItag,") &&
                detail.contains("chunkOffsetBytes = pending.deadChunkOffsetBytes,") &&
                detail.contains("chunkTotalBytes = pending.deadChunkTotalBytes") &&
                !detail.contains("kind = source.deathKind(),")
        )
    }

    @Test
    fun `an inline trailer that never resolves still leaves a trace`() {
        assertTrue(
            "the phone's hero used to swallow the failure entirely",
            mobileDetail().contains(
                "Log.w(TAG, \"Detail hero trailer key=\$key failed to resolve\", error)"
            )
        )
    }

    @Test
    fun `detail dispatches on the form factor at its entry point`() {
        val detail = detailScreen()
        val dispatch = detail.indexOf("if (!FormFactor.isTv)")
        val mobileCall = detail.indexOf("DetailScreenMobile(")
        assertTrue("DetailScreen must branch on FormFactor.isTv", dispatch >= 0)
        assertTrue("the mobile branch must call DetailScreenMobile", mobileCall > dispatch)
        val callBlock = detail.substring(mobileCall)
            .substringBefore("val scope = rememberCoroutineScope()")
        assertTrue(
            "the branch must hand over the same type, id, callbacks and ViewModel",
            callBlock.contains("type = type") &&
                callBlock.contains("id = id") &&
                callBlock.contains("onNavigateStreams = onNavigateStreams") &&
                callBlock.contains("viewModel = viewModel")
        )
        assertTrue(
            "the route's deep link and its artwork must reach the phone (the " +
                "cover splash is painted from them, and the deep link is what " +
                "auto-plays)",
            callBlock.contains("initialTarget = initialTarget") &&
                callBlock.contains("initialPoster = initialPoster") &&
                callBlock.contains("initialBackdrop = initialBackdrop") &&
                callBlock.contains("initialClearLogo = initialClearLogo") &&
                callBlock.contains("initialOverview = initialOverview")
        )
        assertTrue(
            "and the two resolved-art hand-backs, so the splash can show the " +
                "title's own clearlogo and still",
            callBlock.contains("onClearLogoResolved = onClearLogoResolved") &&
                callBlock.contains("onBackdropResolved = onBackdropResolved")
        )
        assertTrue(
            "the branch must return, so the TV page never composes on a phone",
            callBlock.contains("return")
        )
        assertTrue(
            "the TV page must still be the focus-driven one it was",
            detail.substringAfter("val scope = rememberCoroutineScope()")
                .contains("playTargetFor")
        )
    }

    @Test
    fun `the mobile detail loads the shared view model itself`() {
        val mobile = mobileDetail()
        assertTrue(
            "a phone never composes the TV body, so the entry effect that loads " +
                "the page has to live here too - without it the screen sits on " +
                "its empty state forever",
            mobile.contains("viewModel.load(")
        )
        assertTrue(
            "the route's own art is offered as the initial meta, exactly as on TV",
            mobile.contains("initialMeta = Meta(")
        )
        assertTrue(
            "the deep link arms the auto-play flag (it also keeps the cover splash up)",
            mobile.contains("isDeepLinkAutoPlay = initialTarget != null")
        )
        assertTrue(
            "the resume season is the one the deep link names",
            mobile.contains("initialSeason = initialTarget?.season")
        )
    }

    @Test
    fun `the mobile detail is built on the touch twins and the mobile theme`() {
        val mobile = mobileDetail()
        assertTrue(
            "the screen must apply MobileTheme",
            mobile.contains("MobileTheme {")
        )
        assertTrue(
            "the primary action must be the touch button",
            mobile.contains("ui.components.touch.KBButton")
        )
        assertTrue(
            "More Like This must use the touch tile that follows the global " +
                "landscape switch",
            mobile.contains("ui.components.touch.TouchGlobalPosterCard")
        )
        assertTrue(
            "every long-press menu must be the touch sheet",
            mobile.contains("ui.components.touch.PosterContextMenu")
        )
        assertFalse(
            "the mobile detail must not import a tv-material3 widget",
            mobile.contains("import androidx.tv.material3.")
        )
    }

    @Test
    fun `the mobile detail reads the tv detail view model`() {
        val mobile = mobileDetail()
        listOf(
            "viewModel.meta",
            "viewModel.tmdbDetail",
            "viewModel.episodes",
            "viewModel.loadedSeason",
            "viewModel.resumeInfo",
            "viewModel.targetEpisode",
            "viewModel.playButtonText",
            "viewModel.completedEpisodeIds",
            "viewModel.inProgressByStreamId",
            "viewModel.loadEpisodesForSeason(",
            "viewModel.watchedEpisodeKeys",
            "viewModel.simklWatchedEpisodes",
            "viewModel.resolvedPosterIds",
            "viewModel.allReviews",
            "viewModel.collection",
            "viewModel.simklPageUrl"
        ).forEach { read ->
            assertTrue("mobile Detail must read $read", mobile.contains(read))
        }
    }

    @Test
    fun `both play paths build the shared streams target`() {
        val mobile = mobileDetail()
        assertTrue(
            "a movie must wait for the verified root before opening streams",
            mobile.contains("viewModel.awaitStreamRootId(id)")
        )
        assertTrue(
            "the movie target must carry the resume position and TMDB runtime",
            mobile.contains("contentType = \"movie\"") &&
                mobile.contains("resumeInfo?.positionMs")
        )
        assertTrue(
            "a series must play the episode row's own resolved stream id",
            mobile.contains("contentType = \"series\"") &&
                mobile.contains("streamId = episode.streamId")
        )
        assertTrue(
            "the episode title must carry the Sx Ey marker the picker re-parses",
            mobile.contains("append(\" S\").append(season)") &&
                mobile.contains("append(\" E\").append(episode.episodeNumber)")
        )
        assertTrue(
            "starting over must be expressible (the TV's second path)",
            mobile.contains("startFromBeginning = fromStart") &&
                mobile.contains("openMovie(fromStart = true)")
        )
        assertTrue(
            "an episode play must hand the player the aired season size, as TV does",
            mobile.contains("totalEpisodesInSeason =") &&
                mobile.contains("airedEpisodesInSeason")
        )
        assertTrue(
            "the detail screen must still be able to go back without a new callback",
            mobile.contains("LocalOnBackPressedDispatcherOwner")
        )
    }

    @Test
    fun `the logo ladder is the tv page's, and its art is handed up`() {
        val mobile = mobileDetail()
        assertTrue(
            "the clearlogo is TMDB's English mark (the add-on logo is not a " +
                "fallback on TV and must not become one here)",
            mobile.contains("tmdbImage(tmdbDetail?.bestLogoPath(), \"w500\")")
        )
        assertTrue(
            "the resolved logo reaches the cover splash",
            mobile.contains("onClearLogoResolved)")
        )
        assertTrue(
            "only real widescreen art is reported as a backdrop, never the " +
                "poster fallback",
            mobile.contains("onBackdropResolved)")
        )
        assertTrue(
            "the chosen detail still is what the hero draws",
            mobile.contains("ImageOverrides.SCREEN_DETAIL")
        )
    }

    @Test
    fun `the deep link plays itself once the page has metadata`() {
        val mobile = mobileDetail()
        assertTrue(
            "the auto-play must be latched so it fires once",
            mobile.contains("autoPlayed = true") && mobile.contains("var autoPlayed")
        )
        assertTrue(
            "it opens the deep link's own target, not a re-derived one",
            mobile.contains("val target = initialTarget ?: return@LaunchedEffect") &&
                mobile.contains("target.copy(")
        )
        assertTrue(
            "a movie deep link waits for its resume row: the position is the " +
                "point of the open",
            mobile.contains("resumeInfo == null")
        )
    }

    @Test
    fun `the media row is the shared projection, with the viewer and override menu`() {
        val mobile = mobileDetail()
        assertTrue(
            "the pages come from the same rule object the TV row uses",
            mobile.contains("DetailMediaRow.tabs(") &&
                mobile.contains("DetailMediaRow.trailers(mediaVideos)") &&
                mobile.contains("MediaTab.BACKDROPS -> mediaBackdrops") &&
                mobile.contains("MediaTab.POSTERS -> mediaPosters") &&
                mobile.contains("DetailMediaArt.backdrops(") &&
                mobile.contains("DetailMediaArt.posters(")
        )
        assertTrue(
            "the pages are the payload the detail call already carries",
            mobile.contains("tmdbDetail?.videos?.results.orEmpty()") &&
                mobile.contains("tmdbDetail?.images?.backdrops.orEmpty()") &&
                mobile.contains("tmdbDetail?.images?.posters.orEmpty()")
        )
        assertTrue(
            "a trailer card plays through the shared launcher and an artwork " +
                "card opens the viewer",
            mobile.contains(
                "DetailTrailerLaunch.play( context, scope, video, imdbId = trailerImdbId, " +
                    "tmdbId = tmdbDetail?.id, type = normalizedType, " +
                    // The title travels too, so the player names the trailer
                    // instead of showing the bare word (2026-12-07).
                    "titleName = tmdbDetail?.title ?: tmdbDetail?.name,"
            ) &&
                mobile.contains("onFailure = {") &&
                mobile.contains("showPillToast(") &&
                mobile.contains("R.string.detail_couldnt_play_trailer") &&
                mobile.contains("viewerPages = pages.ifEmpty {") &&
                mobile.contains("viewerPage = start.coerceAtLeast(0)") &&
                mobile.contains("ImageViewerDialog(")
        )
        assertTrue(
            "a video the player cannot open says so instead of swallowing the press",
            mobile.contains("unplayable") &&
                (mobile.contains("\"UNAVAILABLE\"") ||
                    mobile.contains("R.string.episode_unavailable"))
        )
        assertTrue(
            "the long press offers the surface rows and writes the choice",
            mobile.contains("DetailMediaRow .overrideRows(") &&
                mobile.contains("ImageOverrides.choose(") &&
                mobile.contains("ImageOverrides.reset(")
        )
        assertTrue(
            "the trailer intents live in one place, shared with the TV page",
            details().contains("fun intent(") &&
                details().contains("EXTRA_TRAILER_VIDEO_ID") &&
                // Wrapped since 2026-12-07: the call also carries the title and
                // the video's own name, for the trailer's display name.
                detailScreen().contains("DetailTrailerLaunch.intent( context, source, videoId")
        )
    }

    @Test
    fun `reviews and the collection are on the page`() {
        val mobile = mobileDetail()
        assertTrue(
            "the bundled reviews plus the extra pages the ViewModel fetched",
            mobile.contains("allReviews.ifEmpty { tmdbDetail?.reviews?.results.orEmpty() }")
        )
        assertTrue(
            "a review opens full, and a spoiler starts gated",
            mobile.contains("ReviewDialog(") &&
                (mobile.contains("REVEAL SPOILER") ||
                    mobile.contains("R.string.detail_reveal_spoiler"))
        )
        assertTrue(
            "a collection part opens its own detail page by IMDb id, as on TV",
            mobile.contains("viewModel.resolveImdbId(part.id, \"movie\")")
        )
        assertTrue(
            "and a recommendation resolves its id the same way",
            mobile.contains("viewModel.resolveImdbId(item.id, type)")
        )
    }

    @Test
    fun `the reviews are painted under the collection and More Like This, above the Media row`() {
        val mobile = mobileDetail()
        val collection = mobile.indexOf("item(key = \"collection\") {")
        val recs = mobile.indexOf("item(key = \"recommendations\") {")
        val reviews = mobile.indexOf("item(key = \"reviews\") {")
        val media = mobile.indexOf("item(key = \"media\") {")

        assertTrue("the reviews are on the phone's page", reviews >= 0)
        assertTrue(
            "and they are painted under the collection and More Like This - the " +
                "rails that lead to the next title - and above the Media row, " +
                "the same order the television paints (see DetailRow)",
            collection in 0 until recs &&
                recs < reviews &&
                reviews < media
        )
    }

    @Test
    fun `the touch menus cover episodes, seasons and posters`() {
        val mobile = mobileDetail()
        assertTrue(
            "an episode row raises the episode menu",
            mobile.contains("episodeMenu = EpisodeMenuTarget(")
        )
        assertTrue(
            "a season chip raises the season menu",
            mobile.contains("seasonMenu = SeasonMenuTarget(")
        )
        assertTrue(
            "the menus carry the TV rows",
            mobile.contains("viewModel.markEpisodeWatched(") &&
                mobile.contains("viewModel.markPreviousWatched(") &&
                mobile.contains("viewModel.markSeasonWatched(") &&
                mobile.contains("viewModel.markSeasonUnwatched(") &&
                mobile.contains("viewModel.markSeriesWatched(") &&
                mobile.contains("viewModel.markSeriesUnwatched()")
        )
        assertTrue(
            "a poster menu can add to the library and hide",
            mobile.contains("LibraryAddTarget(") && mobile.contains("hideTarget(")
        )
        assertTrue(
            "the menus are ordered by the shared sheet, and spoiler-free hides " +
                "an episode's name before it is played",
            mobile.contains("SpoilerFree.hidesIdentity(") &&
                mobile.contains("SpoilerFree.episodeLabel(")
        )
    }

    @Test
    fun `collection and More Like This posters carry the shared captions`() {
        val mobile = mobileDetail()

        val collection = mobile
            .substringAfter("items(collectionParts")
            .substringBefore("item(key = \"recommendations\")")
        assertTrue(
            "a collection part draws the caption block every other poster row has",
            collection.contains("TouchPosterCaptions(")
        )
        assertTrue(
            "with the part's own title, year and score",
            collection.contains("title = part.title ?: part.name") &&
                collection.contains("year = part.releaseDate?.take(4)") &&
                collection.contains("rating = part.voteAverage")
        )

        val tile = mobile
            .substringAfter("private fun RecommendationTile(")
            .substringBefore("private fun ReviewTile(")
        assertTrue(
            "a More Like This tile draws the same caption block",
            tile.contains("TouchPosterCaptions(")
        )
        assertTrue(
            "from the recommendation's own title, year and score",
            tile.contains("title = item.title ?: item.name") &&
                tile.contains("year = (item.releaseDate ?: item.firstAirDate)?.take(4)") &&
                tile.contains("rating = item.voteAverage")
        )
    }

    @Test
    fun `the genre and keyword chips open the Tag pages the TV chips do`() {
        val mobile = mobileDetail()

        assertTrue(
            "the phone page must take the route's tag callback, as the TV page does",
            mobile.contains("onNavigateTag: (Int, String, Boolean) -> Unit")
        )
        assertTrue(
            "and the route must hand it over to the mobile branch",
            detailScreen().substringAfter("DetailScreenMobile(")
                .substringBefore("val scope = rememberCoroutineScope()")
                .contains("onNavigateTag = onNavigateTag")
        )

        assertTrue(
            "the title's genres are a chip rail, not a line of text",
            mobile.contains("val genreChips by viewModel.genreTags.collectAsStateWithLifecycle()") &&
                mobile.contains("genreChips,") &&
                mobile.contains("key = { it.key }")
        )
        assertTrue(
            "a genre chip opens that genre's page with the TV's arguments",
            mobile.contains("onNavigateTag(genre.id, genre.name, false)")
        )

        assertTrue(
            "the TMDB keywords are drawn too, from the same listing the TV row reads",
            mobile.contains("tmdbDetail?.keywords?.list().orEmpty()") &&
                mobile.contains("keywords,") &&
                mobile.contains("key = { \"keyword:\" + it.id }")
        )
        assertTrue(
            "a keyword chip is the keyword page, and it keeps the TV chip's hash mark",
            (mobile.contains("label = \"#\" + keyword.name") ||
                mobile.contains("R.string.detail_hash_name")) &&
                mobile.contains(
                    "onNavigateTag(keyword.id, keyword.name, true)"
                )
        )

        assertTrue(
            "the meta line no longer names the genres as dead text beside the chips",
            !mobile.substringAfter("private fun detailMetaLine(")
                .substringBefore("private fun episodeTargetTitle(")
                .contains("detail.genres")
        )
    }

    @Test
    fun `the MDBList ratings strip is drawn from the shared source rule`() {
        val mobile = mobileDetail()

        assertTrue(
            "the page reads the same ratings flow the TV page does",
            mobile.contains(
                "val mdbListRatings by viewModel.mdbListRatings.collectAsStateWithLifecycle()"
            )
        )
        assertTrue(
            "and builds the strip through the shared source rule",
            mobile.contains("mdbListRatingSources(")
        )
        assertTrue(
            "with TMDB's score as the fallback chip, exactly as on TV",
            mobile.contains("tmdbFallback = tmdbDetail?.voteAverage?.takeIf { it > 0.0 }")
        )
        assertTrue(
            "a title with no scores draws no empty strip",
            mobile.contains("ratingSources.isNotEmpty() || tvdbScore != null") &&
                mobile.contains("MobileRatingsStrip(")
        )
        assertTrue(
            "and each brand mark keeps its own colour in the shared chips",
            mobile.contains("MdbListRatingChips(") &&
                source("com/kennyb1201/kbstream/ui/components/MdbListRatingChips.kt")
                    .contains("tint = source.tint")
        )

        // One line, not two: the strip under a paragraph of synopsis used to
        // wrap its last chips onto a second row that read as more body text.
        val strip = mobile.substringAfter("private fun MobileRatingsStrip(")
            .substringBefore("private fun DetailFactRow(")
        assertTrue(
            "the phone takes the best-known brands through the shared rule",
            strip.contains("mobileRatingSources(sources)")
        )
        assertTrue(
            "W3: the phone reuses the shared compact chip composable with TVDB as a peer",
            strip.contains("MdbListRatingChips(") &&
                strip.contains("compact = true") &&
                strip.contains("tvdbScore = tvdbScore")
        )
        assertFalse(
            "the phone no longer carries a second chip implementation",
            strip.contains("Row(") || strip.contains("FlowRow(")
        )
    }

    @Test
    fun `the trailer plays in the phone's hero under the trailer settings`() {
        val mobile = mobileDetail()

        // The one renderer: the TV Home hero's pooled player, not a second
        // ExoPlayer stack written for this page.
        val header = mobile.substringAfter("private fun MobileDetailHeader(")
            .substringBefore("/** One episode row")
        assertTrue(
            "the hero must draw the shared inline trailer player",
            header.contains("HeroInlineTrailerPlayer(")
        )
        assertTrue(
            "with the resolved source, its start position and the mute switch",
            header.contains("source = trailerPlayback.source") &&
                header.contains("startPositionMs = trailerPlayback.startPositionMs") &&
                header.contains("muted = trailerMuted")
        )

        // Detail autoplay and delay are its own prefs; mute is the one shared
        // hero mute (spec 2026-12-17).
        listOf(
            "AppPreferences.getDetailTrailerAutoplay(context)",
            "AppPreferences.getDetailTrailerDelayMs(context)",
            "AppPreferences.getHeroTrailerMuted(context)"
        ).forEach { pref ->
            assertTrue("the Detail trailer must follow $pref", mobile.contains(pref))
        }
        listOf(
            "AppPreferences.getHeroTrailerAutoplay(context)",
            "AppPreferences.getHeroTrailerDelayMs(context)"
        ).forEach { pref ->
            assertFalse("the Detail trailer must not read $pref", mobile.contains(pref))
        }
        // One effect does the dwell AND the resolve, keyed on a request
        // COUNTER. The version this replaced had two: one that set a
        // `trailerRequested` flag after the dwell, and a resolve keyed on that
        // flag which cleared it. Clearing a key cancels the effect that is
        // running, so every resolve died a frame in and the phone's hero never
        // left the backdrop - the "trailers aren't autoplaying on mobile"
        // report.
        assertFalse(
            "the flag the resolve used to clear must not come back",
            mobile.contains("trailerRequested")
        )
        assertTrue(
            "the request is a counter the resolve can read without changing it",
            mobile.contains("var trailerRequest by remember(trailerKey) {") &&
                mobile.contains("mutableIntStateOf(0)")
        )
        assertTrue(
            "and the dwell and the resolve are one effect keyed on it",
            Regex(
                "LaunchedEffect\\(\\s*trailerKey,\\s*trailerAutoplay,\\s*" +
                    "trailerDelayMs,\\s*trailerRequest\\s*\\)"
            ).containsMatchIn(mobile) &&
                mobile.contains("delay(trailerDelayMs)") &&
                mobile.contains("if (!trailerAutoplay) return@LaunchedEffect")
        )
        assertTrue(
            "the request is consumed by its own counter, which is not a key: " +
                "writing a key inside the effect is what cancelled the resolve",
            mobile.contains("trailerServed = trailerRequest") &&
                !Regex("LaunchedEffect\\([^)]*trailerServed").containsMatchIn(mobile)
        )
        assertFalse(
            "and nothing in the page may reset the request counter itself",
            Regex("trailerRequest\\s*=").containsMatchIn(mobile)
        )

        // The press no longer leaves the page.
        val cta = mobile.substringAfter("item(key = \"cta\")")
            .substringBefore("item(key = \"tags\")")
        assertFalse(
            "the TRAILER button must play in the hero, not open the fullscreen player",
            cta.contains("DetailTrailerLaunch.play(")
        )
        assertTrue(
            "the same pick the button offers is the one that plays",
            mobile.contains("TrailerPick.best(tmdbDetail?.videos?.results)") &&
                mobile.contains("trailerRequest += 1")
        )

        // The shared resolve, the retry ladder, and the pool's release.
        assertTrue(
            "every resolve goes through the shared launcher, carrying the retry's " +
                "exclusions and the title's own IMDb id",
            mobile.contains(
                ".resolvePlayableUrl( key, excludeClients = pending?.excludedClients ?: emptySet(), " +
                    "imdbId = trailerImdbId, tmdbId = tmdbDetail?.id, type = normalizedType )"
            )
        )
        // The 2026-10-30 report: the trailer died at ~20 s at the same spot on
        // both attempts. What made that possible was a retry that only re-signed
        // and seeked back to the position that had just refused, so the shape
        // that replaced it is pinned here: a planned request (a different URL
        // class first, a skip past the death only for an identical replay), not
        // an attempt counter.
        assertTrue(
            "a death is planned by the ladder rather than counted",
            mobile.contains("heroTrailerRetryPlan(") &&
                mobile.contains("identicalReplays = trailerIdenticalReplays") &&
                mobile.contains("deadClient = TrailerPlayerLauncher.cachedSigningClient(key)")
        )
        assertFalse(
            "the one-attempt counter it replaced must not come back",
            Regex("trailerAttempt\\b").containsMatchIn(mobile)
        )
        assertTrue(
            "the retry starts where the ladder says, not always where it died",
            mobile.contains("val startAt = pending?.resumeAtMs ?: 0L") &&
                mobile.contains("heroTrailer = HeroTrailerPlayback(source, startAt)")
        )
        assertTrue(
            "and a class change is offered to the resolve, which is what makes " +
                "the retry a different request",
            mobile.contains("trailerExcludedClients = plan.excludedClients") &&
                mobile.contains("TrailerPlayerLauncher.invalidate(key)")
        )
        // An identity refusal is not the same death as a spent ladder, so the
        // kind is the refusal's own label when that is what failed.
        assertTrue(
            "the chunk range and format that died are read for the death line",
            mobile.contains("PoTokenTrace.chunkDeathFor(key)") &&
                mobile.contains("val deadItag = signedUrl?.let { googlevideoItag(it) }") &&
                mobile.contains("else source?.deathKind()")
        )
        assertTrue(
            "and the death is written to the trace the diagnostics report prints",
            mobile.contains("PoTokenTrace.recordTrailerDeath(") &&
                mobile.contains("chunkOffsetBytes = chunk?.offsetBytes")
        )
        assertTrue(
            "the refusal path walks the same ladder, so a 403 mid-stream is not " +
                "silently fatal on this surface",
            header.contains("onIdentityBlocked = onTrailerRefused") &&
                mobile.contains("onTrailerRefused = { positionMs, durationMs ->") &&
                mobile.contains("requestTrailerRetry(positionMs, durationMs, identity = true)")
        )
        assertTrue(
            "stopping and leaving the page silence the pooled player",
            mobile.contains("TrailerPlayerPool.releaseForReuse()")
        )
    }

    @Test
    fun `the phone draws the network and production chips and the details block`() {
        val mobile = mobileDetail()
        val detail = detailScreen()

        assertTrue(
            "the phone page takes the Studio callback the TV page's chips hand over",
            mobile.contains("onNavigateStudio: (Int, String, Boolean) -> Unit")
        )
        assertTrue(
            "and the form-factor branch passes it through",
            detail.substringAfter("DetailScreenMobile(")
                .substringBefore("viewModel = viewModel")
                .contains("onNavigateStudio = onNavigateStudio")
        )
        assertTrue(
            "a series names its networks, a title its production companies - the " +
                "TV page's two rails, by their own headings",
            mobile.contains("MobileSectionTitle(\"Networks\")") &&
                mobile.contains("MobileSectionTitle(\"Production\")")
        )
        assertTrue(
            "each chip opens that company's Studio page, a network flagged as one",
            mobile.contains("TouchStudioChip(") &&
                mobile.contains("onNavigateStudio(network.id, network.name, true)") &&
                mobile.contains("onNavigateStudio(company.id, company.name, false)")
        )
        assertTrue(
            "the facts block is the shared rule under the reference's heading, " +
                "with the awards text the ViewModel published",
            mobile.contains("detailFacts(normalizedType, tmdbDetail, awards)") &&
                mobile.contains("val awards by viewModel.awards.collectAsStateWithLifecycle()") &&
                mobile.contains(
                    "MobileSectionTitle(detailFactsTitle(normalizedType == \"movie\"))"
                ) &&
                mobile.contains("DetailFactRow(fact)") &&
                mobile.contains("DetailFactDivider()")
        )
    }

    /**
     * The TV's long press on the Play button ("Play Manually") had no phone
     * twin, so a movie had no way at all to reach the source list from this
     * page - the only picker door was an episode row's long press. A hold on
     * the Play button is that door now, for the episode a tap would start, and
     * it must arrive at the picker marked as a manual pick or Auto-select
     * jumps straight to the player and the list is never seen.
     */
    @Test
    fun `the play button carries the view model's label, so it says what the press does`() {
        val mobile = mobileDetail()
        assertTrue(
            "the button is labelled from the ViewModel's derived label - the " +
                "same string the television's button reads - rather than a \"Play\" " +
                "of the page's own making",
            mobile.contains("label = playButtonText")
        )
        assertFalse(
            "and the page must not build a label of its own: a fixed string here " +
                "is exactly how a half-watched film went back to offering \"Play\"",
            mobile.contains("\"Play S") || mobile.contains("\"Resume S")
        )
    }

    @Test
    fun `the episode cards tick from the season's watched set`() {
        val mobile = mobileDetail()
        assertTrue(
            "the season's watched set - Simkl, Trakt, MDBList and this profile's " +
                "own marks - is the same set the season and episode menus mark from",
            mobile.contains("WatchedEpisodeState.effectiveWatchedEpisodesForSeason(") &&
                mobile.contains("val watchedInSeason = remember(")
        )
        assertTrue(
            "and a card's watched state reads it: checking only completed stream " +
                "ids left an episode the menu had just marked, or a tracker had " +
                "reported watched, without its checkmark",
            mobile.contains("episode.episodeNumber in watchedInSeason")
        )
        assertTrue(
            "the spoiler-free mask must use the same answer as the tick, not the " +
                "completed ids alone",
            mobile.contains("watched = isWatched")
        )
    }

    @Test
    fun `the play button's hold plays from the beginning and manual pick still opens the picker`() {
        val mobile = mobileDetail()
        assertTrue(
            "the play CTA's hold starts the same play target from the beginning",
            mobile.contains("onLongClick = { playCurrent(fromStart = true) }")
        )
        assertTrue(
            "manual pick must build the same target a tap would, flagged manual",
            mobile.contains("fun openCurrentStreams()") &&
                mobile.contains("openMovie(fromStart = false, manual = true)") &&
                mobile.contains("openEpisode(it, currentSeason, manual = true)")
        )
        assertTrue(
            "the manual marker must be keyed the way the picker keys its streams, " +
                "or it never matches and the picker auto-selects anyway",
            mobile.contains(
                "ManualSourceSelection.request(\"\${target.contentType}:\${target.streamId}\")"
            )
        )
        assertTrue(
            "and a tap must still be the plain resume path",
            mobile.contains("fun playCurrent(fromStart: Boolean = false)") &&
                mobile.contains("openEpisode(it, currentSeason, fromStart = fromStart)")
        )
    }

    /**
     * A poster menu's "Play from Beginning" is the same one-shot request shape
     * as "Play Manually" above: the shared long-press sheet raises it and then
     * navigates to Detail, where it has to be read. The TV page has always
     * consumed it; the phone never did, so the row landed on Details and
     * stopped - and the page went on playing from the saved progress (field
     * report 2026-11-25). The START OVER button and the episode menu's own row
     * both reach a from-start play directly; only the poster-menu path was dead.
     */
    @Test
    fun `a poster menu's play from beginning is delivered, not parked on the page`() {
        val mobile = mobileDetail()
        assertTrue(
            "the page must read the poster menu's request as it appears, once - " +
                "consume() clears it whether it was fresh or stale, so a second " +
                "arrival cannot replay it",
            mobile.contains("startOver = PlayFromBeginningSelection.consume(type, id)")
        )
        assertTrue(
            "and deliver it through the same from-start play START OVER uses, " +
                "once the page's own target exists - never on a page still loading",
            mobile.contains(
                "if (!startOver || startOverDelivered || isLoading) " +
                    "return@LaunchedEffect"
            ) &&
                mobile.contains("startOverDelivered = true") &&
                mobile.contains("playCurrent(fromStart = true)")
        )
        assertTrue(
            "the delivery must be the Play button's own target with the position " +
                "zeroed and the begin-from flag set - position 0 alone lets the " +
                "player fall back to the saved history",
            mobile.contains("openMovie(fromStart = fromStart)") &&
                mobile.contains("openEpisode(it, currentSeason, fromStart = fromStart)") &&
                mobile.contains("startFromBeginning = fromStart")
        )
        assertTrue(
            "a series waits for its listing before it can name an episode, and " +
                "names the one the Play button would have played",
            mobile.contains(
                "if (normalizedType == \"series\" && episodesLoading) " +
                    "return@LaunchedEffect"
            ) &&
                mobile.contains("val episode = if (resumeHere) targetEpisode else seasonEpisodes.firstOrNull()")
        )
    }

    /**
     * A poster menu's "Play Manually" on any other screen can only reach THIS
     * page: the shared long-press sheet derives that row from the caller's own
     * "Go to Details", and the play target (a series' next episode above all)
     * is resolved here. The TV page has always read that request as it appears
     * and handed it on to the picker; the phone never did, so the row landed on
     * Details and stopped - the picker only opened after a second, Play press,
     * which is the field report this covers.
     */
    @Test
    fun `a poster menu's play manually is delivered, not parked on the page`() {
        val mobile = mobileDetail()
        assertTrue(
            "the page must read the poster menu's request as it appears, once",
            mobile.contains("manualPick = ManualSourceSelection.consume()")
        )
        assertTrue(
            "and deliver it through the same picker route the Play hold uses, " +
                "once the page's own target exists - never on a page still loading",
            mobile.contains(
                "if (!manualPick || manualPickDelivered || isLoading) " +
                    "return@LaunchedEffect"
            ) &&
                mobile.contains("manualPickDelivered = true") &&
                mobile.contains("openCurrentStreams()")
        )
        assertTrue(
            "a series waits for its listing before it can name an episode, and " +
                "must not park on an empty one - the Play button's fallback is " +
                "the same first file",
            mobile.contains(
                "if (normalizedType == \"series\" && episodesLoading) " +
                    "return@LaunchedEffect"
            )
        )
    }

    @Test
    fun `the header's copy and calls to action step aside for the trailer`() {
        val mobile = mobileDetail()
        val header = mobile.substringAfter("private fun MobileDetailHeader(")
            .substringBefore("/** One episode row")

        // ONE animation for the title block AND the CTA row under it: the row
        // lives in its own LazyColumn item, and a fade remembered there would
        // replay from full alpha every time it scrolled back into view.
        assertTrue(
            "the fade is keyed on playback, so end, failure and stop all restore it",
            mobile.contains("targetValue = if (heroTrailer != null) 0f else 1f")
        )
        assertTrue(mobile.contains("chromeAlpha = { heroChrome }"))
        assertTrue(
            "the CTA row takes the same fade",
            mobile.contains(".graphicsLayer { alpha = heroChrome }")
        )
        assertTrue(
            "the header's title block takes it through the layer, alpha only",
            header.contains("alpha = chromeAlpha().coerceIn(0f, 1f)")
        )

        // The back button and the close mark are drawn before the faded column:
        // the way out of the trailer must not be part of what fades.
        val fadedFrom = header.indexOf("alpha = chromeAlpha()")
        val closeMark = header.indexOf("R.string.detail_stop_trailer_2")
        assertTrue("the header draws its own close mark", closeMark >= 0)
        assertTrue("the close mark must sit outside the faded column", closeMark < fadedFrom)
        assertTrue(
            "and so must the back button",
            header.indexOf("MobileBackButton(") in 0 until fadedFrom
        )
    }
}
