package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's two profile-wide gates, on every source (spec 2026-12-09).
 *
 * Kenny asked whether Pick something goes through the kids ceiling and the
 * digital-release filter. Everywhere already did, because `discoverKB` carries
 * both inside the query; the device rows only half did - Continue Watching was
 * never vetted, and no row was asked the release question. These pins keep the
 * answer "yes, on every source" true without re-reading a network call: they
 * assert the wiring, and the rules themselves are pinned where they live.
 */
class PickerFilterGapsContractTest {

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val viewModel by lazy {
        source("com/kennyb1201/kbstream/ui/search/PickerViewModel.kt")
    }

    @Test
    fun `one gate pass covers the local rows and the history rows`() {
        assertTrue(
            "the kids pass vets Library, Watchlist AND Continue Watching - the " +
                "history was the source no gate had seen",
            viewModel.contains("private suspend fun gateKids(local: List<PickerCandidate>, " +
                "cont: List<PickerCandidate>)") &&
                viewModel.contains("(local + cont).map { MetaPreview(")
        )
        assertTrue(
            "and it is asked on every history update, not only on a library push",
            viewModel.contains("_continue.value = rows.map(::continueCandidate)") &&
                viewModel.contains("gateSources()")
        )
    }

    @Test
    fun `the release filter is the app's own, switch-gated, on both device sources`() {
        assertTrue(
            "the filter is the id-keyed face of the app-wide rule, so it answers " +
                "from the same caches and keeps what it cannot read",
            viewModel.contains("tmdb.filterByHomeAvailabilityById(") &&
                viewModel.contains("releasedYear = { it.year }")
        )
        assertTrue(
            "and nothing runs while the switch is off: filter off is unchanged",
            viewModel.contains("val digital = tmdb.isDigitalFilterEnabled()") &&
                viewModel.contains("if (digital) gateDigital()")
        )
    }

    @Test
    fun `filtering happens before the grid, the shuffle and the count`() {
        assertTrue(
            "the gates write back into the SOURCES, which is what the offer, the " +
                "shuffle pool and the count are all built from",
            viewModel.contains("_local.update { rows -> rows.filter { it.key in keep } }") &&
                viewModel.contains("_continue.update { rows -> rows.filter { it.key in keep } }")
        )
        assertTrue(
            "the offer is still the one place that composes them",
            viewModel.contains("candidates = local + cont + catalog,")
        )
        assertTrue(
            "and the popup can only show a title the offer holds",
            viewModel.contains("val index = shuffleIndex(matches.size, exclude)")
        )
    }

    @Test
    fun `a row change during a pass is answered by the pass`() {
        assertTrue(
            "a second push while the gates run must not be left unvetted",
            viewModel.contains("val mark = gateGeneration") &&
                viewModel.contains("if (gateGeneration == mark) return@launch")
        )
    }
}
