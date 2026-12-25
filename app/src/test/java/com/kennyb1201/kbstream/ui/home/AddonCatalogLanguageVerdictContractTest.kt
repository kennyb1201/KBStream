package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-25, Batch B: addon catalog rails use the browse-language verdict.
 *
 * Addon previews carry no original language, so the behind-row pass resolves
 * each preview through the shared TMDB detail cache and hides known-foreign
 * originals when the filter is on. Unknown/unresolvable titles stay; paging
 * runs the same verdict; Top Today stays exempt.
 */
class AddonCatalogLanguageVerdictContractTest {

    private val vm by lazy { source(HOME_VM) }
    private val tmdb by lazy { source(TMDB) }
    private val screen by lazy { source(HOME_SCREEN) }

    @Test
    fun `the repository verdict uses the shared detail cache and fail-open predicate`() {
        val verdict = tmdb.substringAfter("suspend fun filterByBrowseLanguageMetas(")
            .substringBefore("/**\n     * Drop every item above")
        assertTrue(
            "the filter is off when browseLanguage is null",
            verdict.contains("val language = browseLanguage() ?: return metas")
        )
        assertTrue(
            "it resolves through the same enriched-detail cache and permits as kids/digital",
            verdict.contains("fetchEnrichedMetaCached(") &&
                verdict.contains("availabilitySemaphore.withPermit")
        )
        assertTrue(
            "it shares the fail-open predicate",
            verdict.contains("browseLanguageAllowsOriginal(original, language)")
        )
        assertTrue(
            "an unresolvable detail stays fail-open",
            verdict.contains("detail?.originalLanguage") &&
                verdict.contains(".getOrNull()")
        )
    }

    @Test
    fun `the behind-row pass applies language and records hides in the scoped memo`() {
        val behind = vm.substringAfter("private suspend fun filterCatalogRowBehind(")
            .substringBefore("private suspend fun fetchCatalogThrottled(")
        assertTrue(
            "the verdict pass runs the language filter after ceiling/availability",
            behind.contains("filterByBrowseLanguageMetasWithCount(") &&
                behind.contains("ceilingAndAvailability")
        )
        assertTrue(
            "language-hidden ids ride the existing hidden set and scope memo",
            behind.contains("val hidden = askedIds - keptIds") &&
                behind.contains("catalogHiddenIds.compute(railKey)") &&
                behind.contains("if (hidden.isEmpty()) return keptIds")
        )
        assertTrue(
            "the verdict scope still keys on the language filter",
            vm.contains("val language = tmdbRepository.browseLanguage().orEmpty()") &&
                vm.contains("lang=\$language")
        )
    }

    @Test
    fun `paging runs the same language verdict and records hidden ids`() {
        val paging = vm.substringAfter("fun loadMoreForRail(railKey: String)")
            .substringBefore("fun watchedKey(")
        assertTrue(
            "page 2+ filters through the shared language verdict",
            paging.contains("filterByBrowseLanguageMetasWithCount(filteredBase)")
        )
        assertTrue(
            "its hides are recorded before the append",
            paging.contains("catalogHiddenIds.compute(railKey)") &&
                paging.indexOf("catalogHiddenIds.compute(railKey)") <
                paging.indexOf("rail.copy(")
        )
        val grid = vm.substringAfter("private suspend fun fetchGridPage(")
            .substringBefore("// ---- Watched state after a page append ----")
        assertTrue(
            "the open catalog grid uses the same verdict",
            grid.contains("filterByBrowseLanguageMetasWithCount(filteredBase)")
        )
    }

    @Test
    fun `Top Today stays exempt from the language verdict`() {
        val pinned = vm.substringAfter("private suspend fun loadPinnedTopTodayRails(")
            .substringBefore("private val _libraryRailItems")
        assertFalse(
            "the ranked feed is still published as sent",
            pinned.contains("filterByBrowseLanguageMetas") ||
                pinned.contains("PinnedVerdictsBehind(")
        )
    }

    @Test
    fun `toggling the language filter rebuilds rails on return`() {
        val resume = vm.substringAfter("fun onHomeResumed()")
            .substringBefore("private fun applyActiveProfile")
        assertTrue(
            "the browse language is an input to the rebuild check",
            resume.contains("currentBrowseLanguage = tmdbRepository.browseLanguage()") &&
                resume.contains("currentBrowseLanguage != lastAppliedBrowseLanguage")
        )
        assertTrue(
            "the last applied value is recorded with the build",
            vm.contains("lastAppliedBrowseLanguage =\n            tmdbRepository.browseLanguage()")
        )
    }

    @Test
    fun `a removed focused card lands on its nearest surviving neighbour in painted order`() {
        assertEquals(
            "still present stays",
            "B",
            nearestSurvivingCardKey(listOf("A", "B", "C"), listOf("A", "B", "C"), "B")
        )
        assertEquals(
            "removed middle card lands on the next survivor",
            "C",
            nearestSurvivingCardKey(listOf("A", "B", "C"), listOf("A", "C"), "B")
        )
        assertEquals(
            "removed tail card lands on the previous survivor",
            "B",
            nearestSurvivingCardKey(listOf("A", "B", "C"), listOf("A", "B"), "C")
        )
        assertEquals(
            "removed head card lands on the new head",
            "B",
            nearestSurvivingCardKey(listOf("A", "B"), listOf("B"), "A")
        )
        assertNull(
            "an emptied rail has no card to land on",
            nearestSurvivingCardKey(listOf("A"), emptyList(), "A")
        )
        assertTrue(
            "the screen wires the neighbour landing with the catalog key prefix",
            screen.contains("nearestSurvivingCardKey(oldKeys, newKeys, focusedKey)") &&
                screen.contains("verdict removed focused card; landed neighbour key=")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, relative)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val TMDB = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    }
}
