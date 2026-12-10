package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker asks for English titles and re-checks every row it gets (spec
 * 2026-12-09, "lots of foreign stuff in Pick Something").
 *
 * The browse rails have honoured Settings' English-only switch since the 0.9.4xx
 * pass; the picker's own /discover read never did, so the one screen whose job
 * is "what do I watch right now" was the one screen offering foreign
 * broadcasters' slates. Two things have to stay true for it to read as fixed:
 * the request carries the language, and a row that came back is checked anyway
 * (a page can carry a title the query could not exclude).
 *
 * Pinned as source because the wiring is the fix: the rule it calls has its own
 * plain-JVM test (PickerEnglishFilterTest).
 */
class PickerEnglishFilterContractTest {

    private val viewModel = source("ui/search/PickerViewModel.kt")
    private val rules = source("ui/search/PickerRules.kt")

    private val catalogPage by lazy {
        viewModel.substringAfter("private suspend fun catalogPage(")
            .substringBefore("private fun TmdbDiscoverItem.toCandidate(")
    }

    private val loadCatalog by lazy {
        viewModel.substringAfter("internal fun loadCatalog()")
            .substringBefore("private suspend fun catalogPage(")
    }

    @Test
    fun `the request carries the language`() {
        assertTrue(
            "the switch the browse rails use, not a picker-only copy of it",
            loadCatalog.contains("val language = tmdb.browseLanguage()")
        )
        assertTrue(
            "sent as with_original_language on every page of the read",
            catalogPage.contains("withOriginalLanguage = language")
        )
        assertTrue(
            "and the kids ceiling plus the digital filter still ride in the same query",
            catalogPage.contains("withRuntimeLte = cap") &&
                catalogPage.contains("voteCountGte = VOTE_FLOOR")
        )
    }

    @Test
    fun `every row that comes back is checked again`() {
        assertTrue(
            "the row's own original_language decides, with unknown kept",
            catalogPage.contains("row.originalLanguage == null ||") &&
                catalogPage.contains("row.originalLanguage.equals(language, ignoreCase = true)")
        )
        assertTrue(
            "and the candidate carries the language, so the shuffle pool can " +
                "answer for a row that is already loaded",
            viewModel.contains("originalLanguage = originalLanguage,")
        )
        assertTrue(
            "the shared rule is what names a row foreign",
            rules.contains("internal fun foreignOnly(candidate: PickerCandidate)")
        )
    }

    @Test
    fun `the read widens before it relaxes the language`() {
        assertTrue(
            "an English-only read that kept nothing keeps asking",
            loadCatalog.contains("PickerCatalogRules.widenAllowed(pagesRead)")
        )
        assertTrue(
            "and the relax is after that, on the widened read's empty answer only",
            loadCatalog.indexOf("widenAllowed(pagesRead)") <
                loadCatalog.indexOf("languageRelaxed = true")
        )
        assertTrue(
            "the relaxed read is the one that drops the query parameter",
            loadCatalog.contains("read(1, null)")
        )
        assertTrue(
            "a short page ends the widening, so it cannot spend requests on a " +
                "catalog that has nothing after it",
            loadCatalog.contains("lastPageSize >= PickerCatalogRules.PAGE_SIZE")
        )
    }

    @Test
    fun `the raw page size is what decides whether another page exists`() {
        assertTrue(
            "raw and kept are separate numbers in the page result",
            viewModel.contains("private data class CatalogPage(val raw: Int, val kept: List<TmdbDiscoverItem>)")
        )
        assertTrue(
            "and the page-advanced rule reads the raw one",
            loadCatalog.contains("fullPageSize = maxOf(fullPageSize, result.raw)")
        )
        assertFalse(
            "a full page whose rows were all foreign must not look like the end " +
                "of the feed",
            loadCatalog.contains("maxOf(fullPageSize, result.kept.size)")
        )
    }

    @Test
    fun `the shuffle pool follows the language, the grid keeps its own rule`() {
        assertTrue(
            "the pool is built by the rule, not inline",
            viewModel.contains("pickerShufflePool(") &&
                viewModel.contains("allowForeign = languageRelaxed")
        )
        assertTrue(
            "the grid is still the chip-filtered offer",
            viewModel.contains("pickerOffer(") &&
                viewModel.contains("candidates = local + cont + catalog")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
