package com.kennyb1201.kbstream.ui.actor

import com.kennyb1201.kbstream.data.library.HiddenTitleKeys
import com.kennyb1201.kbstream.data.library.HiddenTitles
import com.kennyb1201.kbstream.data.tmdb.TmdbPersonCredit
import com.kennyb1201.kbstream.data.tmdb.TmdbRepository
import com.kennyb1201.kbstream.ui.components.hideTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actor Batch G: performance and tap honesty (zero strings).
 *
 * The sort memo, resolve-batch fairness, tap gate and hide identity are pure
 * rules asserted directly; the Compose wiring is pinned by source contracts
 * because these behaviors need a TV/phone to press.
 */
class ActorBatchGContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun read(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(path: String): String =
        read(path).replace(Regex("\\s+"), " ")

    private val tvActorPath = "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"
    private val phoneActorPath = "com/kennyb1201/kbstream/ui/mobile/ActorScreenMobile.kt"
    private val vmPath = "com/kennyb1201/kbstream/ui/actor/ActorViewModel.kt"
    private val menuPath = "com/kennyb1201/kbstream/ui/components/PosterCardMenuSemantics.kt"
    private val globalCardPath = "com/kennyb1201/kbstream/ui/components/GlobalPosterCard.kt"
    private val touchCardPath = "com/kennyb1201/kbstream/ui/components/touch/TouchGlobalPoster.kt"
    private val contextMenuPath = "com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt"

    private fun credit(
        id: Int,
        title: String = "Title $id",
        mediaType: String = "movie",
        character: String? = "Role",
        department: String? = null,
        job: String? = null,
        releaseDate: String? = "2020-01-01"
    ): TmdbPersonCredit = TmdbPersonCredit(
        id = id,
        title = title,
        mediaType = mediaType,
        character = character,
        department = department,
        job = job,
        releaseDate = releaseDate,
        voteCount = 100,
        popularity = 10.0,
        voteAverage = 7.0
    )

    // ── G1: phone sorts off the main thread, memoized ────────────────────

    @Test
    fun `the sort memo runs one pass per payload and sort choice`() {
        val memo = ActorFilmographySortMemo()
        val first = listOf(
            credit(1, title = "Zulu", releaseDate = "2010-01-01"),
            credit(2, title = "Alpha", releaseDate = "2021-01-01")
        )
        val byYear = memo.sorted(first, ActorFilmographySort.YEAR)
        assertEquals(listOf("Alpha", "Zulu"), byYear.map { it.title })
        assertEquals(1, memo.sortPasses)

        val again = memo.sorted(first, ActorFilmographySort.YEAR)
        assertTrue("same payload and sort returns the cached list", byYear === again)
        assertEquals("recomposition or filter churn does not re-sort", 1, memo.sortPasses)

        val byTitle = memo.sorted(first, ActorFilmographySort.TITLE)
        assertEquals(listOf("Alpha", "Zulu"), byTitle.map { it.title })
        assertEquals("a new sort choice runs one pass", 2, memo.sortPasses)

        val refreshed = listOf(credit(3, title = "Bravo", releaseDate = "2019-01-01")) + first
        memo.sorted(refreshed, ActorFilmographySort.TITLE)
        assertEquals("a new payload runs one pass", 3, memo.sortPasses)
    }

    @Test
    fun `phone computes its filmography snapshot off the main thread from memoized sorts`() {
        val phone = flat(phoneActorPath)
        assertTrue(
            "phone derives one snapshot off-main and keys it by payload/filter/sort",
            phone.contains("LaunchedEffect( actorId, person, expectedLoadIdentity, filmographySort, resolvedCreditIds, hiddenTitleKeys, onlyShowLanguage )") &&
                phone.contains("withContext(Dispatchers.Default)") &&
                phone.contains("castSortMemo.sorted(viewModel.sortedCredits(person), filmographySort)") &&
                phone.contains("crewSortMemo.sorted(viewModel.sortedCrewCredits(person), filmographySort)") &&
                phone.contains("ActorPhoneFilmography(")
        )
        val vm = flat(vmPath)
        assertTrue(
            "the ViewModel's cast/crew filmographies are remembered by payload identity",
            vm.contains("@Synchronized fun sortedCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit>") &&
                vm.contains("if (person === castSortedSource) return castSortedCache") &&
                vm.contains("@Synchronized fun sortedCrewCredits(person: TmdbPersonDetail?): List<TmdbPersonCredit>") &&
                vm.contains("if (person === crewSortedSource) return crewSortedCache")
        )
    }

    // ── G2: menu actions remembered per tile ─────────────────────────────

    @Test
    fun `shared menu action lists are remembered by identity with live handlers`() {
        val menu = flat(menuPath)
        assertTrue(
            "both shared overloads remember their action list",
            Regex("return remember\\(").findAll(menu).count() >= 2
        )
        assertTrue(
            "callback handlers are read through rememberUpdatedState, not captured stale",
            menu.contains("val latestOnClick = rememberUpdatedState(onClick)") &&
                menu.contains("val latestOnWatched = rememberUpdatedState(onWatched)") &&
                menu.contains("val latestOnPlayManually = rememberUpdatedState(onPlayManually)") &&
                menu.contains("onClick = { latestOnClick.value() }") &&
                menu.contains("onWatched = latestOnWatched.value?.let")
        )
        assertTrue(
            "the remember keys include the title/menu identity",
            menu.contains("libraryTarget, hideTarget )") &&
                menu.contains("libraryTarget, hide, callers.keys )")
        )
        val tv = flat(tvActorPath)
        val phone = flat(phoneActorPath)
        assertTrue(
            "Actor cards and tiles still consume the shared remembered helper",
            tv.contains("val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(") &&
                phone.contains("val menuActions = com.kennyb1201.kbstream.ui.components.rememberPosterCardMenuActions(")
        )
    }

    // ── G3: image rungs right-sized ──────────────────────────────────────

    @Test
    fun `poster and backdrop rungs follow the drawn cell size`() {
        val tmdbPoster = "https://image.tmdb.org/t/p/w500/abc.jpg"
        assertEquals(
            "a 110dp-class cell requests the w342 poster rung",
            "https://image.tmdb.org/t/p/w342/abc.jpg",
            TmdbRepository.cardPosterUrl(tmdbPoster, 220)
        )
        assertEquals(
            "a width above 342px keeps the w500 rung",
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            TmdbRepository.cardPosterUrl(tmdbPoster, 500)
        )
        assertEquals(
            "a 190dp-class backdrop panel requests w780, never w1280",
            "https://image.tmdb.org/t/p/w780/abc.jpg",
            TmdbRepository.cardBackdropUrl("https://image.tmdb.org/t/p/w1280/abc.jpg")
        )
        val fanart = "https://assets.fanart.tv/fanart/movies/1/backdrop/abc.jpg"
        assertEquals(
            "never-foreign selection is unchanged: non-TMDB art is untouched",
            fanart,
            TmdbRepository.cardBackdropUrl(fanart)
        )
    }

    @Test
    fun `Actor surfaces pass their drawn box and phone header uses the card backdrop rung`() {
        val global = flat(globalCardPath)
        val touch = flat(touchCardPath)
        assertTrue(
            "shared cards accept and forward request pixel dimensions to their art rungs",
            global.contains("requestWidthPx: Int = 0, requestHeightPx: Int = 0") &&
                global.contains("requestWidthPx = requestWidthPx, requestHeightPx = requestHeightPx") &&
                global.contains("requestWidthPx = requestWidthPx )") &&
                touch.contains("requestWidthPx: Int = 0, requestHeightPx: Int = 0") &&
                touch.contains("requestWidthPx = requestWidthPx")
        )
        val tv = flat(tvActorPath)
        val phone = flat(phoneActorPath)
        assertTrue(
            "TV and phone credit cards pass request dims from their drawn tile",
            tv.contains("val requestWidthPx = with(density) { tileWidth.toPx() }.roundToInt()") &&
                tv.contains("requestWidthPx = requestWidthPx, requestHeightPx = requestHeightPx") &&
                phone.contains("val requestWidthPx = with(density)") &&
                phone.contains("requestWidthPx = requestWidthPx, requestHeightPx = requestHeightPx")
        )
        assertTrue(
            "the phone header backdrop is sized at the card rung; TV hero stays full-size",
            phone.contains("backdropUrl = TmdbRepository.cardBackdropUrl( imageOverrideBackdropUrl(") &&
                tv.contains(".size(1280, 720)")
        )
    }

    // ── G4: resolve batch fairness, cancellation and backdrop payload ────

    @Test
    fun `the resolve batch interleaves cast and crew under one budget`() {
        val cast = (1..40).map { credit(it, title = "Film $it", mediaType = "movie") }
        val crew = (100..104).map {
            credit(it, title = "Directed $it", mediaType = "tv", department = "Directing", job = "Director")
        }
        val batch = buildActorResolveBatch(cast, crew, emptySet(), cap = 10)
        assertEquals(10, batch.credits.size)
        val crewCount = batch.credits.count { it.credit.id in 100..104 }
        assertEquals("crew work is not starved behind a long cast list", 5, crewCount)
        assertEquals("both rails are represented in the budget", 5, batch.credits.size - crewCount)
        assertTrue(batch.credits.any { it.mediaType == "movie" })
        assertTrue(batch.credits.any { it.mediaType == "series" })
    }

    @Test
    fun `hidden and duplicate rows do not consume resolve slots`() {
        val cast = listOf(
            credit(1, title = "Kept", mediaType = "movie"),
            credit(1, title = "Kept duplicate", mediaType = "movie"),
            credit(2, title = "Hidden film", mediaType = "movie"),
            credit(3, title = "Survivor", mediaType = "movie")
        )
        val hidden = HiddenTitleKeys.keysFor("movie", listOf("2"))
        val batch = buildActorResolveBatch(cast, emptyList(), hidden, cap = 2)
        assertEquals(listOf(1, 3), batch.credits.map { it.credit.id })
        assertEquals(1, batch.skippedHidden)
        assertEquals(1, batch.skippedDuplicate)
    }

    @Test
    fun `resolve batch is fair, cancellable and backdrop needs no detail fetch`() {
        val vm = flat(vmPath)
        assertTrue(
            "the old cast-first take(60) and serial detail fetch are gone",
            !vm.contains(".take(60)") &&
                !vm.contains("getDetailByTmdbId") &&
                vm.contains("buildActorResolveBatch(") &&
                vm.contains("cast = sortedCredits(person),") &&
                vm.contains("crew = sortedCrewCredits(person),") &&
                vm.contains("hiddenTitleKeys = hiddenKeys")
        )
        assertTrue(
            "stale resolution is cancelled and logs its diagnostics count",
            vm.contains("private var resolveJob: Job? = null") &&
                vm.contains("resolveJob?.cancel()") &&
                vm.contains("fun cancelResolutionBatch(actorId: Int)") &&
                vm.contains("resolve batch cancelled personId=")
        )
        assertTrue(
            "backdrops use the shared ranked hero resolver with payload fallback (Batch H3)",
            vm.contains("heroArtworkRepository.resolve(") &&
                vm.contains("private suspend fun rankedBackdropUrl(") &&
                vm.contains("_topWorkBackdropUrl.value = rankedUrl") &&
                vm.contains("_headerBackdropUrl.value = url") &&
                !vm.contains("_topWorkBackdropUrl.value = topCredit.backdropPath") &&
                !vm.contains("_headerBackdropUrl.value = credit.backdropPath")
        )
        val tv = flat(tvActorPath)
        val phone = flat(phoneActorPath)
        assertTrue(
            "both screens cancel the stale batch on page exit/profile switch",
            tv.contains("DisposableEffect(actorId) { onDispose { viewModel.cancelResolutionBatch(actorId) } }") &&
                phone.contains("DisposableEffect(actorId) { onDispose { viewModel.cancelResolutionBatch(actorId) } }")
        )
        assertTrue(
            "phone landscape prewarm matches TV",
            phone.contains("LaunchedEffect(movies, tvShows, crewCredits)") &&
                phone.contains("ACTOR_ART_PREWARM_COUNT") &&
                phone.contains("GlobalLandscapeArtCache.resolve(")
        )
    }

    // ── G5: credit tap pending state ─────────────────────────────────────

    @Test
    fun `the tap gate ignores re-taps until navigation or failure`() {
        val gate = ActorCreditTapGate()
        assertTrue(gate.begin("movie:1"))
        assertEquals("movie:1", gate.pendingKey())
        assertFalse("a double tap is ignored while the first is pending", gate.begin("movie:1"))
        assertFalse("even a different card cannot ride a pending tap", gate.begin("series:2"))
        gate.finish()
        assertNull(gate.pendingKey())
        assertTrue("failure or navigation re-enables the card", gate.begin("movie:1"))
    }

    @Test
    fun `both surfaces paint pending and route failure through the gate`() {
        val vm = flat(vmPath)
        assertTrue(
            "the resolve leg is bounded and can report failure",
            vm.contains("resolveCapMs: Long = ACTOR_NAVIGATE_RESOLVE_CAP_MS") &&
                vm.contains("withTimeoutOrNull(resolveCapMs)") &&
                vm.contains("onFailure?.invoke()")
        )
        val tv = flat(tvActorPath)
        val phone = flat(phoneActorPath)
        assertTrue(
            "TV paints pending and clears on navigate/failure",
            tv.contains("val creditTapGate = remember(actorId) { ActorCreditTapGate() }") &&
                tv.contains("if (creditTapGate.begin(cardKey))") &&
                tv.contains("pending = pendingCreditId == cardKey") &&
                tv.contains("ActorCreditPendingOverlay(visible = pending)") &&
                tv.contains("onCreditTapFailure()")
        )
        assertTrue(
            "phone paints pending and clears on navigate/failure",
            phone.contains("val creditTapGate = remember(actorId) { ActorCreditTapGate() }") &&
                phone.contains("if (!creditTapGate.begin(cardKey)) return") &&
                phone.contains("pending = pendingCreditKey == viewModel.creditItemId(credit)") &&
                phone.contains("ActorCreditPendingOverlay(visible = pending)") &&
                phone.contains("announce(latestCreditTapFailure.value)")
        )
    }

    // ── G6: hide identity complete ───────────────────────────────────────

    @Test
    fun `hide keys are canonical across tv and series and survive unhide`() {
        val tvKeys = HiddenTitleKeys.keysFor("tv", listOf("123", "tt0133093"))
        val seriesKeys = HiddenTitleKeys.keysFor("series", listOf("123", "tt0133093"))
        assertEquals("tv and series produce the same stored keys", seriesKeys, tvKeys)
        assertTrue(tvKeys.contains("series::tmdb:123"))
        assertTrue(tvKeys.contains("id::tt0133093"))

        val target = hideTarget(
            title = "The Show",
            mediaType = "tv",
            posterUrl = "/poster.jpg",
            ids = listOf("123", "tt0133093"),
            year = 2024
        )
        assertNotNull(target)
        assertEquals("the menu records the canonical hide type", "series", target!!.mediaType)
        val stored = HiddenTitleKeys.keysFor(target.mediaType, target.ids)
        assertEquals(stored, tvKeys)
        assertTrue(
            "Home/Detail/Library all match the Actor hide",
            HiddenTitles.hides(stored, "tv", "The Show", 2024, "123", "tt0133093") &&
                HiddenTitles.hides(stored, "series", "The Show", 2024, "tt0133093") &&
                HiddenTitles.hides(stored, "movie", "The Show", 2024, "tt0133093") &&
                !HiddenTitles.hides(stored, "movie", "The Show", 2024, "123")
        )
        assertFalse(
            "removing the stored keys restores the title everywhere",
            HiddenTitles.hides(stored - seriesKeys, "series", "The Show", 2024, "123", "tt0133093")
        )
        val menu = flat(contextMenuPath)
        assertTrue(
            "hideTarget canonicalizes the media type at the shared menu builder",
            menu.contains("mediaType = HiddenTitles.normalizedType(mediaType)")
        )
        val tv = flat(tvActorPath)
        val phone = flat(phoneActorPath)
        assertTrue(
            "Actor cards record both the TMDB and resolved IMDb identities",
            tv.contains("listOf(credit.id.toString(), resolvedImdbId),") &&
                phone.contains("listOf(credit.id.toString(), resolvedImdbId),")
        )
    }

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
}
