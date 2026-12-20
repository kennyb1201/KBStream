package com.kennyb1201.kbstream.data.home

import com.kennyb1201.kbstream.ui.home.HomePinnedSnapshot
import com.kennyb1201.kbstream.ui.search.BrowseEntry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B invariant: Auto/English keep the exact pre-selector feed URL and
 * snapshot scope; explicit languages partition feed, warm, snapshot, genre and
 * billboard cache keys; localized genre labels keep stable IDs and cached
 * keyword/collection identities stay canonical.
 */
class LanguageSelectorBatchBContractTest {

    @Test
    fun `Auto and English keep the byte-identical Top Today manifest URL`() {
        assertEquals(PinnedRailsSpec.MANIFEST_URL, PinnedRailsSpec.manifestUrlFor(null))
        assertEquals(PinnedRailsSpec.MANIFEST_URL, PinnedRailsSpec.manifestUrlFor(""))
        assertEquals(PinnedRailsSpec.MANIFEST_URL, PinnedRailsSpec.manifestUrlFor("en"))
        assertEquals("en", PinnedRailsSpec.feedLanguage(null))
        assertEquals("en", PinnedRailsSpec.feedLanguage("auto"))
        assertEquals("en", PinnedRailsSpec.feedLanguage("xx"))
    }

    @Test
    fun `explicit language localizes feed parameters and partitions cache keys`() {
        val spanish = PinnedRailsSpec.manifestUrlFor("es")
        assertTrue(spanish.contains("|posterLang=es|"))
        assertTrue(spanish.contains("|listLang=es/"))
        assertTrue(spanish.endsWith("/manifest.json"))
        assertNotEquals(PinnedRailsSpec.MANIFEST_URL, spanish)
        assertNotEquals(PinnedRailsSpec.baseUrl, PinnedRailsSpec.baseUrlFor("es"))
        assertEquals(
            PinnedRailsSpec.MANIFEST_URL.substringBefore("/manifest.json"),
            PinnedRailsSpec.baseUrlFor("en")
        )
        assertTrue(PinnedRailsSpec.isPinnedManifestUrl(PinnedRailsSpec.MANIFEST_URL))
        assertTrue(PinnedRailsSpec.isPinnedManifestUrl(spanish))
        assertTrue(!PinnedRailsSpec.isPinnedManifestUrl("https://example.com/manifest.json"))

        val englishScope = HomePinnedSnapshot.scopeOf("profile-1", kidsCeiling = false)
        assertTrue(englishScope.startsWith("profile-1|kids=false"))
        assertTrue(englishScope.endsWith("|v2"))
        val spanishScope = HomePinnedSnapshot.scopeOf(
            "profile-1",
            kidsCeiling = false,
            languageTag = "es"
        )
        assertNotEquals(englishScope, spanishScope)
        assertTrue(spanishScope.contains("|lang=es|"))
    }

    @Test
    fun `localized labels keep the resolved id and canonical identity`() {
        val entry = BrowseEntry(123, "war")
        val localized = entry.withLocalizedLabel("guerra")
        assertEquals(123, localized.id)
        assertEquals("guerra", localized.name)
        assertEquals("war", localized.canonicalName)
        assertEquals("war", localized.withLocalizedLabel("war").name)
        assertEquals("war", localized.withLocalizedLabel("").name)
    }

    @Test
    fun `feed trending genre and browse localization are wired with language partitions`() {
        val api = read("data/tmdb/TmdbApiService.kt")
        listOf(
            "getTvOnTheAir",
            "getTrendingMoviesDiscover",
            "getTrendingTvDiscover",
            "getTrendingMoviesDayDiscover",
            "getTrendingTvDayDiscover"
        ).forEach { fn ->
            val body = api.substringAfter("suspend fun $fn(").substringBefore("):")
            assertTrue("$fn must send the rail language query", body.contains("@Query(\"language\") language: String? = TmdbLanguage.railLanguageTag()"))
        }
        assertTrue(api.contains("@Query(\"language\") language: String? = null"))
        val repo = read("data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("suspend fun getLocalizedBrowseGenres(languageTag: String)"))
        assertTrue(repo.contains("localizedBrowseGenreCache"))
        val vm = read("ui/search/SearchViewModel.kt")
        assertTrue(vm.contains("fun refreshBrowseLanguage()"))
        assertTrue(vm.contains("getLocalizedBrowseGenres(language)"))
        assertTrue(vm.contains("entry.withLocalizedLabel(localizedGenreNames[entry.id] ?: entry.canonicalName)"))
        val catalog = read("ui/search/SearchBrowseCatalog.kt")
        assertTrue(catalog.contains("val canonicalName: String = name"))
        val screen = read("ui/search/SearchScreen.kt")
        assertTrue(screen.contains("viewModel.refreshBrowseLanguage()"))

        val warm = read("data/home/HomePinnedWarm.kt")
        assertTrue(warm.contains("PinnedRailsSpec.baseUrlFor("))
        val home = read("ui/home/HomeViewModel.kt")
        assertTrue(home.contains("val fallbackBaseUrl = PinnedRailsSpec.baseUrl"))
        assertTrue(home.contains("PinnedRailsSpec.isPinnedManifestUrl(addon.manifestUrl)"))
        assertTrue(home.contains("languageTag = AppLanguage.preferredContentLanguage("))
        assertTrue(home.contains("AppLanguage.preferredContentLanguage(getApplication())"))
        val lang = read("data/tmdb/TmdbLanguage.kt")
        assertTrue(lang.contains("fun railLanguageTag(): String?"))
        val snapshot = read("ui/home/HomePinnedSnapshot.kt")
        assertTrue(snapshot.contains("languageTag: String = \"en\""))
    }

    private fun read(relative: String): String {
        val file = File(findMainJavaRoot(), "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainJavaRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
