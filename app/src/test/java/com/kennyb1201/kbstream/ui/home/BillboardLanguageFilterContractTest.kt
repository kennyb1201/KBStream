package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.tmdb.browseLanguageAllowsOriginal
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-25: billboard trending-day follows the browse language filter.
 *
 * Auto + English-only must not show a known non-English original in the hero.
 * The filter is the same fail-open predicate the guest rails use; null/unknown
 * originals stay, and turning the filter off passes every row through.
 */
class BillboardLanguageFilterContractTest {

    @Test
    fun `the language predicate drops known foreign originals and keeps unknown`() {
        assertTrue("English passes under English-only", browseLanguageAllowsOriginal("en", "en"))
        assertTrue("case does not matter", browseLanguageAllowsOriginal("EN", "en"))
        assertFalse("a known non-English original is dropped", browseLanguageAllowsOriginal("ja", "en"))
        assertTrue("an unknown original fails open", browseLanguageAllowsOriginal(null, "en"))
        assertTrue("filter off passes a foreign original", browseLanguageAllowsOriginal("ja", null))
    }

    @Test
    fun `trending-day applies the language predicate before the ceiling`() {
        val tmdb = source(TMDB)
        val page = tmdb.substringAfter("suspend fun trendingDayPage(mediaType: String, page: Int = 1)")
            .substringBefore("data class TrendingDayPage")
        assertTrue(
            "the page reads the browse language",
            page.contains("val language = browseLanguage()")
        )
        assertTrue(
            "and filters through the shared predicate",
            page.contains("browseLanguageAllowsOriginal(row.originalLanguage, language)")
        )
        assertTrue(
            "the language pass runs before the kids ceiling",
            page.indexOf("browseLanguageAllowsOriginal") in
                0 until page.indexOf("kidsFilter(languageRows)")
        )
        assertTrue(
            "the dropped count is exposed for diagnostics",
            page.contains("droppedForeign = droppedForeign") &&
                tmdb.contains("val droppedForeign: Int = 0")
        )
    }

    @Test
    fun `the billboard feed cache key includes the language filter`() {
        val vm = source(HOME_VM)
        val load = vm.substringAfter("fun loadBillboardTrendingDay(force: Boolean = false)")
            .substringBefore("billboardTrendingJob = viewModelScope.launch")
        assertTrue(
            "toggling English-only changes the cached-for key",
            load.contains("tmdbRepository.browseLanguage().orEmpty()")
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
        const val TMDB = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    }
}
