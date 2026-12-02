package com.kennyb1201.kbstream.data.history

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The id flavors a local history read must cover (field report 2026-12-02).
 *
 * "Shows that ive previously watched have the eye marker on the posters but the
 * details are missing watch markers on episodes." The eye resolves a title's
 * twin offline, from `imdb_resolution_cache`; Detail asked TMDB live and dropped
 * the twin whenever that answer failed or had aged out, so one screen saw the
 * completed rows and the other saw none.
 */
class LocalHistoryIdFormsTest {

    @Test
    fun `the route, its cached twins and the live answer all count`() {
        assertEquals(
            listOf("tt1234567", "tmdb:456", "imdb:tt1234567"),
            LocalHistoryIdForms.of(
                routeId = "tt1234567",
                cachedFlavors = listOf("tmdb:456", "imdb:tt1234567"),
                tmdbId = 456,
                liveImdbId = "tt1234567"
            )
        )
    }

    @Test
    fun `an offline-cached twin still answers when the live lookup does not`() {
        // The report's shape: a "tt..." route, a TMDB lookup that did not
        // answer (offline, TTL miss), and rows filed under "tmdb:<n>".
        assertEquals(
            listOf("tt1234567", "tmdb:456"),
            LocalHistoryIdForms.of(
                routeId = "tt1234567",
                cachedFlavors = listOf("tmdb:456"),
                tmdbId = null,
                liveImdbId = null
            )
        )
    }

    @Test
    fun `the resolved TMDB id is always a form`() {
        assertEquals(
            listOf("tt1234567", "tmdb:456"),
            LocalHistoryIdForms.of(
                routeId = "tt1234567",
                cachedFlavors = emptyList(),
                tmdbId = 456,
                liveImdbId = null
            )
        )
    }

    @Test
    fun `a synthetic detail's -1 sentinel is not a TMDB form`() {
        assertEquals(
            listOf("addon:videos"),
            LocalHistoryIdForms.of(
                routeId = "addon:videos",
                cachedFlavors = emptyList(),
                tmdbId = -1,
                liveImdbId = null
            )
        )
    }

    @Test
    fun `a non-imdb live answer is not a form`() {
        assertEquals(
            listOf("tmdb:456"),
            LocalHistoryIdForms.of(
                routeId = "tmdb:456",
                cachedFlavors = emptyList(),
                tmdbId = 456,
                liveImdbId = "tvdb:81189"
            )
        )
    }

    @Test
    fun `blanks and duplicates collapse`() {
        assertEquals(
            listOf("tmdb:456", "tt1234567"),
            LocalHistoryIdForms.of(
                routeId = " tmdb:456 ",
                cachedFlavors = listOf("", "  ", "tt1234567", "tmdb:456"),
                tmdbId = 456,
                liveImdbId = " tt1234567 "
            )
        )
    }

    @Test
    fun `a blank route has no forms at all`() {
        assertEquals(
            emptyList<String>(),
            LocalHistoryIdForms.of(
                routeId = "   ",
                cachedFlavors = listOf("tmdb:456"),
                tmdbId = 456,
                liveImdbId = "tt1234567"
            )
        )
    }
}
