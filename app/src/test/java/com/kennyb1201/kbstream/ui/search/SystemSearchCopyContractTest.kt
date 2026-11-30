package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The system-search manifest promises only what the provider searches
 * (audit 2026-11-30, B3).
 *
 * The leak: `searchable.xml` said "Search movies, shows and channels" and
 * "Search your add-on catalogs and live TV", while [SearchSuggestionsProvider]
 * reads TMDB's movie and TV endpoints and nothing else - no add-on catalog, no
 * channel or EPG source anywhere. The rows are drawn by the launcher, outside
 * the app's own vetting, so the copy is all a viewer gets to decide whether to
 * trust the box; it must describe the two legs that exist.
 *
 * This is a copy/capability pairing, so it is pinned in the search contract
 * area rather than in a manifest test: a future source added without the copy,
 * or a copy edited without the source, fails here.
 */
class SystemSearchCopyContractTest {

    private val manifest: String by lazy { raw(MANIFEST) }
    private val provider: String by lazy { raw(PROVIDER) }

    private val hint: String by lazy { attribute("android:hint") }
    private val description: String by lazy { attribute("android:searchSettingsDescription") }

    // ── the copy ───────────────────────────────────────────────────────────

    @Test
    fun `the copy names the two media kinds the provider searches`() {
        assertEquals(
            "the hint promised channels the provider cannot return",
            "Search movies and shows",
            hint
        )
        assertEquals(
            "the settings description promised add-on catalogs and live TV, neither of " +
                "which is a global-search source",
            "Search movies and TV shows",
            description
        )
    }

    @Test
    fun `the copy names no source the provider does not search`() {
        val forbidden = listOf("channel", "add-on", "addon", "catalog", "live tv", "epg")
        listOf("hint" to hint, "searchSettingsDescription" to description).forEach { (name, copy) ->
            forbidden.forEach { word ->
                assertFalse(
                    "$name still promises '$word': the provider's only legs are TMDB " +
                        "movies and TV, so the launcher would promise a row that never comes",
                    copy.lowercase().contains(word)
                )
            }
        }
    }

    @Test
    fun `the hint and the description cannot drift apart`() {
        assertTrue(
            "both surfaces must name movies",
            hint.lowercase().contains("movies") && description.lowercase().contains("movies")
        )
        assertTrue(
            "and both must name the show leg - the hint as 'shows', the description as " +
                "'TV shows' - so a one-sided edit fails here",
            hint.lowercase().contains("shows") && description.lowercase().contains("tv shows")
        )
    }

    // ── the capability ─────────────────────────────────────────────────────

    @Test
    fun `the provider's only search legs are TMDB movies and TV`() {
        val legs = Regex("\\.search[A-Za-z]*\\(").findAll(provider).map { it.value }.toList()

        assertEquals(
            "two legs, and the copy names exactly those two kinds; a third source " +
                "added here must come with the manifest copy and vice versa - got $legs",
            listOf(".searchMovies(", ".searchTv("),
            legs
        )
        assertFalse(
            "nothing here searches add-ons, catalogs, channels or an EPG - if that " +
                "ever changes, the copy above has to change with it (and the kids " +
                "ceiling question answered, because the launcher draws these rows)",
            provider.contains("epg", ignoreCase = true) ||
                provider.contains("channel", ignoreCase = true)
        )
    }

    @Test
    fun `the manifest plumbing is untouched`() {
        listOf(
            "android:label=\"@string/app_name\"",
            "android:includeInGlobalSearch=\"true\"",
            "android:searchSuggestAuthority=\"@string/search_suggest_authority\"",
            "android:searchSuggestIntentAction=\"android.intent.action.VIEW\"",
            "android:searchSuggestSelection=\" ?\"",
            "android:searchSuggestThreshold=\"2\""
        ).forEach { attribute ->
            assertTrue("the manifest lost: $attribute", manifest.contains(attribute))
        }
    }

    // ── helpers ────────────────────────────────────────────────────────────

    /** One attribute's value, from the manifest's `<searchable>` element. */
    private fun attribute(name: String): String {
        val match = Regex("$name=\"([^\"]*)\"").find(manifest)
        assertTrue("missing manifest attribute: $name", match != null)
        return match!!.groupValues[1]
    }

    private fun raw(relative: String): String {
        val file = File(findMainRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val MANIFEST = "res/xml/searchable.xml"
        const val PROVIDER = "java/com/kennyb1201/kbstream/ui/search/SearchSuggestionsProvider.kt"
    }
}
