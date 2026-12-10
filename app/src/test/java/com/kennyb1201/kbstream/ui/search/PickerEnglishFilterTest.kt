package com.kennyb1201.kbstream.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's English-only rule and its shuffle pool (spec 2026-12-09).
 *
 * Kenny's report was two things at once: a Pick something grid with "lots of
 * foreign stuff" in it, and a shuffle that could only reach the chips' own
 * sources. Both are decided here, in the rules, so this test is the whole
 * contract: what counts as foreign, what a local row is exempt from, what the
 * pool draws from, and the order the catalog read widens its pages before it
 * loosens the language.
 */
class PickerEnglishFilterTest {

    private fun catalog(
        name: String,
        language: String?,
        rating: Double? = null
    ) = PickerCandidate(
        key = "movie:tmdb:$name",
        id = "tmdb:$name",
        name = name,
        type = "movie",
        rating = rating,
        inCatalog = true,
        originalLanguage = language
    )

    private fun local(name: String, language: String? = null) = PickerCandidate(
        key = "movie:tmdb:$name",
        id = "tmdb:$name",
        name = name,
        type = "movie",
        inLibrary = true,
        originalLanguage = language
    )

    @Test
    fun `a catalog title known to be foreign is foreign`() {
        assertTrue(foreignOnly(catalog("k-drama", "ko")))
        assertTrue(foreignOnly(catalog("telugu", "TE")))
    }

    @Test
    fun `english and unknown stay`() {
        assertFalse(foreignOnly(catalog("english", "en")))
        assertFalse(foreignOnly(catalog("english", "EN")))
        // Unknown is not foreign: the report was a grid of foreign slates, not
        // of titles whose language field TMDB omitted.
        assertFalse(foreignOnly(catalog("unknown", null)))
        assertFalse(foreignOnly(catalog("blank", "   ")))
    }

    @Test
    fun `a title the viewer owns is never foreign`() {
        // A Spanish film in My Library is the viewer's own pick (spec 2026-12-09:
        // local rows unchanged), whatever TMDB says its language is.
        assertFalse(foreignOnly(local("almodovar", "es")))
        assertFalse(foreignOnly(local("almodovar", "es").copy(inLibrary = false, inWatchlist = true)))
    }

    @Test
    fun `the pool drops foreign catalog rows and keeps everything else`() {
        val pool = pickerShufflePool(
            candidates = listOf(
                catalog("english", "en", rating = 8.0),
                catalog("korean", "ko", rating = 9.0),
                catalog("unknown", null, rating = 7.0),
                local("saved", "es")
            )
        )
        assertEquals(listOf("english", "unknown", "saved"), pool.map { it.name })
    }

    @Test
    fun `the pool is every source, not the chips`() {
        // The shuffle is handed the whole loaded set; nothing here reads a chip
        // value, which is what "not only chip selections" means.
        val pool = pickerShufflePool(
            candidates = listOf(
                catalog("catalog", "en"),
                local("library", "en"),
                PickerCandidate(
                    key = "series:tmdb:9",
                    id = "tmdb:9",
                    name = "watchlist",
                    type = "series",
                    inWatchlist = true
                ),
                PickerCandidate(
                    key = "series:tmdb:8",
                    id = "tmdb:8",
                    name = "continue",
                    type = "series",
                    inContinue = true,
                    watch = PickerWatch.PARTIAL
                )
            )
        )
        assertEquals(setOf("catalog", "library", "watchlist", "continue"), pool.map { it.name }.toSet())
    }

    @Test
    fun `tonight's dismissals are still out of the pool`() {
        val hidden = mapOf("movie:tmdb:english" to 5_000L)
        val pool = pickerShufflePool(
            candidates = listOf(catalog("english", "en"), catalog("other", "en")),
            hiddenUntil = hidden,
            nowMs = 4_000L
        )
        assertEquals(listOf("other"), pool.map { it.name })
        // A lapsed dismissal is offered again.
        val lapsed = pickerShufflePool(
            candidates = listOf(catalog("english", "en")),
            hiddenUntil = hidden,
            nowMs = 6_000L
        )
        assertEquals(listOf("english"), lapsed.map { it.name })
    }

    @Test
    fun `a read that had to relax the language keeps its pool`() {
        // The relaxed read is the only case foreign rows may be shuffled: they
        // are all the catalog answered with, so refusing them would leave the
        // shuffle with nothing on a foreign-only catalog.
        val pool = pickerShufflePool(
            candidates = listOf(catalog("korean", "ko")),
            allowForeign = true
        )
        assertEquals(listOf("korean"), pool.map { it.name })
    }

    @Test
    fun `pages widen before the language is relaxed`() {
        // Five more pages of the English catalog, then the filter is relaxed.
        assertTrue(PickerCatalogRules.widenAllowed(PickerCatalogRules.MAX_PAGES))
        assertTrue(PickerCatalogRules.widenAllowed(PickerCatalogRules.MAX_PAGES_ENGLISH - 1))
        assertFalse(PickerCatalogRules.widenAllowed(PickerCatalogRules.MAX_PAGES_ENGLISH))
        assertTrue(
            "the widened cap is past the ordinary one, or nothing was widened",
            PickerCatalogRules.MAX_PAGES_ENGLISH > PickerCatalogRules.MAX_PAGES
        )
    }

    @Test
    fun `a full page of rows that were all dropped still means read on`() {
        // The read is judged on the RAW page size (see the ViewModel's
        // CatalogPage), so this pins the number it compares against: one page of
        // TMDB discover is twenty rows, whatever survived the filter.
        assertTrue(PickerCatalogRules.more(pageSize = 20, loaded = 0, pagesRead = 1))
        assertFalse(PickerCatalogRules.more(pageSize = 20, loaded = 0, pagesRead = PickerCatalogRules.MAX_PAGES))
    }
}
