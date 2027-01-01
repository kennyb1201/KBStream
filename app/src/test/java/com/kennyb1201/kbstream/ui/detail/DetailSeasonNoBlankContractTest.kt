package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A season switch never blanks the episode row (round four F1, 2026-11-16).
 *
 * The dwell (see [DetailSeasonFocusDwellContractTest]) collapses a walk onto the
 * poster the viewer stops on. What was left was the shape of the reload itself:
 * `loadEpisodesForSeason` set `_episodes` to an empty list BEFORE it started, so
 * every settled switch published two `_episodes` values - empty, then filled -
 * and the row tore down and rebuilt its cards in between, re-requesting every
 * episode still from Coil. On a season the viewer had already visited the
 * answer was a 12h cache hit, which made the blank pure cost.
 *
 * The rule now: the previous season's episodes stay on screen until the new
 * season's land. A FAILED load still clears the row - the previous season's
 * episodes under this season's label would be a lie, and the error state needs
 * the room.
 */
class DetailSeasonNoBlankContractTest {

    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt") }

    private fun body(from: String, to: String) =
        viewModel.substringAfter(from).substringBefore(to)

    @Test
    fun `the owner reports the request synchronously and keeps the previous list`() {
        val branch = body(
            "        latestEpisodeSeasonRequest = season\n        // Synchronous requested state:",
            "if (synthetic) {"
        )
        assertTrue(
            "loading and requested state are set before the coroutine starts: $branch",
            branch.contains("_episodesLoading.value = true") &&
                branch.contains("_episodeListingState.value = EpisodeListingState.REQUESTED") &&
                branch.contains("_episodeError.value = null") &&
                !branch.contains("_episodes.value = emptyList()")
        )
    }

    @Test
    fun `the render only paints episodes whose loaded season matches the effective season`() {
        val screen = source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        val phone = source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
        assertTrue(
            "TV gates the painted list on loadedSeason == effectiveSeason",
            screen.contains("if (effectiveSeason != null && vmLoadedSeason == effectiveSeason)")
        )
        assertTrue(
            "phone gates the painted list on loadedSeason == currentSeason",
            phone.contains("if (loadedSeason == currentSeason) episodes else emptyList()")
        )
    }

    @Test
    fun `a failure keeps a same-season stale list but clears a wrong-season one`() {
        val failure = viewModel
            .substringAfter("private fun publishEpisodeFailure(")
            .substringBefore("private fun publishTmdbAnswer(")
        assertTrue(
            "the previous list survives only for the same season, and is not shown under a new one: $failure",
            failure.contains("val stale = _loadedSeason.value == season && _episodes.value.isNotEmpty()") &&
                failure.contains("val published = if (stale) _episodes.value else emptyList()") &&
                failure.contains("_episodeError.value = if (stale) null else message")
        )
    }

    @Test
    fun `a different title still starts from no episodes`() {
        val reset = viewModel
            .substringAfter("_isSyntheticDetail.value = false\n        _airDateCorrections.value = AirDateCorrections.NONE")
            .substringBefore("_inProgressByStreamId.value = emptyMap()")
        assertTrue(
            "opening another title is not a season switch: $reset",
            reset.contains("_episodes.value = emptyList()")
        )
    }

    private fun source(relative: String): String {
        val file = File(mainRootPath(), relative)
        if (!file.isFile) throw AssertionError("source missing: " + file.absolutePath)
        return file.readText()
    }

    private fun mainRootPath(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java")
                if (candidate.isDirectory) return candidate.absolutePath
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
