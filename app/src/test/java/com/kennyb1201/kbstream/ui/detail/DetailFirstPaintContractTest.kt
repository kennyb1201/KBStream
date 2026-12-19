package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail's first paint must not wait on a tracker leg (spec 2026-12-14, F2).
 *
 * The 11:08 paste measured `detailload: bingecat=158277ms firstPaint=82404ms
 * load=82404ms` with the TMDB and add-on legs at 0 ms: first paint equal to the
 * whole load, because the paint was still behind four tracker reads. On a
 * Continue Watching deep link that number was the splash's own wait - the
 * hand-off returns early while `isLoading` is true - which is why a press showed
 * a plain title until the page underneath had finished loading.
 *
 * Behaviour here is a source pin rather than a run: DetailViewModel needs Room,
 * Compose and Android, so the load cannot be driven off-device. What is pinned
 * is the shape that makes the numbers above impossible - the paint happens
 * before the legs, the legs are launched, and their ticks still land.
 */
class DetailFirstPaintContractTest {

    @Test
    fun `the paint no longer waits for a deep-link splash to be replaced`() {
        val load = loadBody()
        val paint = load.indexOf("_isLoading.value = false\n                    markFirstPaint()")
        assertTrue("the early paint is still there", paint > 0)
        val guard = load.substring(0, paint)
        assertFalse(
            "a deep link must paint here too: its splash waits on isLoading",
            guard.contains("if (!isDeepLinkAutoPlay)")
        )
        assertTrue(
            "and the reason is written down where the next reader will look",
            guard.contains("detailload: bingecat=158277ms")
        )
    }

    @Test
    fun `the tracker legs are launched, not awaited`() {
        val load = loadBody()
        assertTrue(
            "one launch for the legs, with the load's old catch as its handler",
            load.contains("viewModelScope.launch(trackerLegFailure) {")
        )
        assertFalse(
            "the old await sits in front of the episode start, which is the bug",
            load.contains("coroutineScope {\n                    val simklWatched")
        )
        // Every leg is awaited inside its own apply job in that launch, so a
        // slow leg never holds another leg's answer.
        assertTrue(
            "all four legs still apply as soon as each answers",
            load.contains("val simklApply = simklWatched?.let") &&
                load.contains("val mdbListApply = mdbListWatched?.let") &&
                load.contains("val traktApply = traktWatched?.let") &&
                load.contains("val bingecatApply = bingecatWatched?.let") &&
                load.contains("listOfNotNull(simklApply, mdbListApply, traktApply, bingecatApply)")
        )
        assertTrue(
            "a leg that throws is logged, not fatal to a page that has painted",
            source(VIEW_MODEL).contains(
                "private val trackerLegFailure = CoroutineExceptionHandler { _, error ->"
            )
        )
    }

    @Test
    fun `the legs still complete the keys that are already on screen`() {
        val load = loadBody()
        val publishAfter = load.indexOf(
            "if (imdbId == id) {\n                        publishWatchedEpisodeKeys(id, localCompletedEntries)"
        )
        assertTrue(
            "the republish is what ticks the show when the leg finally answers",
            publishAfter > 0
        )
        assertTrue(
            "and it only speaks for the title this page is showing",
            load.substring(publishAfter - 400, publishAfter).contains("outlived its load")
        )
    }

    @Test
    fun `a leg that answers after the viewer left is dropped`() {
        val viewModel = source(VIEW_MODEL)
        listOf("applySimklLeg", "applyMdbListLeg", "applyTraktLeg", "applyBingeCatLeg")
            .forEach { leg ->
                val body = viewModel
                    .substringAfter("private fun $leg(")
                    .substringBefore("\n    }\n")
                assertTrue(
                    "$leg must not write another title's slices",
                    body.contains("if (parentId != imdbId)")
                )
            }
    }

    /** The cold-load half of [DetailViewModel.load], without its freshness gate. */
    private fun loadBody(): String {
        val viewModel = source(VIEW_MODEL)
        val start = viewModel.indexOf("                // 2. Fetch Simkl watch states")
        val end = viewModel.indexOf("                // 3. Build merged keys")
        assertTrue("the tracker block moved: re-anchor this pin", start in 1 until end)
        val paint = viewModel.indexOf("val earlyTmdbDetail = tmdbDetailResult.getOrNull()")
        assertTrue("the early paint moved: re-anchor this pin", paint in 1 until start)
        return viewModel.substring(paint, end)
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
    }
}
