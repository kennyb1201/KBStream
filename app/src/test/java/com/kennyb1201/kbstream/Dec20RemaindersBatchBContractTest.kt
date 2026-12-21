package com.kennyb1201.kbstream

import com.kennyb1201.kbstream.data.addon.Stream
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.domain.streamengine.StreamRanker
import com.kennyb1201.kbstream.ui.search.BROWSE_COLLECTION_NAMES
import com.kennyb1201.kbstream.ui.search.BROWSE_KEYWORD_NAMES
import com.kennyb1201.kbstream.ui.search.BrowseEntry
import com.kennyb1201.kbstream.ui.search.browseEntriesFor
import com.kennyb1201.kbstream.ui.search.mergeBrowseEntries
import com.kennyb1201.kbstream.ui.search.pinnedCollectionId
import com.kennyb1201.kbstream.ui.search.pinnedKeywordId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dec 20 remainders Batch B: every production ranker caller threads the
 * profile language; rails/categories live in resources; keyword/collection
 * chips are id-pinned and localization-safe; Catalog Builder defaults follow
 * Region; es/de/ja coverage flips to FULL once the O2 detector passes.
 */
class Dec20RemaindersBatchBContractTest {

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }

    private fun res(name: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res/$name")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("resource missing: $name")
    }

    @Test
    fun `isKnownBadStream requires an explicit language and callers thread the profile language`() {
        val ranker = read("domain/streamengine/StreamRanker.kt")
        assertTrue(
            ranker.contains("internal fun isKnownBadStream(stream: Stream, preferredLanguage: String): Boolean")
        )
        val session = read("ui/player/SourceAddonSession.kt")
        assertTrue(session.contains("preferredLanguage: String,"))
        assertTrue(session.contains("isKnownBadStream(row, preferredLanguage)"))
        listOf(
            "ui/player/MpvPlayerActivity.kt",
            "ui/player/NativePlayerActivity.kt"
        ).forEach { path ->
            val source = read(path)
            assertTrue("$path must thread preferred language", source.contains("AppLanguage.preferredContentLanguage(this)"))
        }
        val english = Stream(title = "Show [English] 1080p", name = "Show [English] 1080p")
        val spanish = Stream(title = "Serie [Español] 1080p", name = "Serie [Español] 1080p")
        assertTrue(StreamRanker.isKnownBadStream(english, "es"))
        assertTrue(!StreamRanker.isKnownBadStream(spanish, "es"))
        assertTrue(!StreamRanker.isKnownBadStream(english, "en"))
    }

    @Test
    fun `rail titles and browse category names are resources with rename priority`() {
        val strings = res("values/strings.xml")
        listOf(
            "home_rail_continue_watching",
            "home_rail_top_picks_for_you",
            "home_rail_upcoming",
            "home_rail_top_movies_today",
            "home_rail_top_shows_today",
            "browse_category_genres",
            "browse_category_services",
            "browse_rail_genres_tags"
        ).forEach { key ->
            assertTrue("missing resource $key", strings.contains("name=\"$key\""))
            listOf("es", "de", "ja").forEach { lang ->
                assertTrue(
                    "$key must land in values-$lang parity",
                    res("values-$lang/strings.xml").contains("name=\"$key\"")
                )
            }
        }
        val prefs = read("data/kb/KBHomeOrderPrefs.kt")
        assertTrue(prefs.contains("fun builtinDefaultTitleRes(key: String): Int?"))
        assertTrue(prefs.contains("fun builtinDefaultTitle(context: Context, key: String): String?"))
        assertTrue(prefs.contains("order.renames[key]?.takeIf { it.isNotBlank() } ?: defaultTitle"))
    }

    @Test
    fun `keyword and collection chips are id-pinned and keep canonical identity when localized`() {
        assertEquals(3335, pinnedKeywordId("halloween"))
        assertNotNull(pinnedCollectionId("Frozen Collection"))
        assertTrue(
            "every keyword chip has a pinned TMDB id",
            BROWSE_KEYWORD_NAMES.all { pinnedKeywordId(it) != null }
        )
        assertTrue(pinnedCollectionId(BROWSE_COLLECTION_NAMES.first()) != null)
        val localized = BrowseEntry(1, "zombi", canonicalName = "zombie")
        val merged = mergeBrowseEntries(
            cached = listOf(localized),
            resolved = emptyList(),
            nameOrder = listOf("zombie")
        )
        assertEquals(listOf("zombi"), merged.map { it.name })
        assertEquals(1, browseEntriesFor("keywords", listOf(localized), isKidsMode = false).size)
        val vm = read("ui/search/SearchViewModel.kt")
        assertTrue(vm.contains("tmdbRepository.getKeywordById(id)"))
        assertTrue(vm.contains("tmdbRepository.getCollectionById("))
        assertTrue(vm.contains("KEY_BROWSE_CATALOG_LANGUAGE"))
        val repo = read("data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("suspend fun getKeywordById(keywordId: Int)"))
        assertTrue(repo.contains("suspend fun getCollectionById("))
        val api = read("data/tmdb/TmdbApiService.kt")
        assertTrue(api.contains("@GET(\"keyword/{keyword_id}\")"))
    }

    @Test
    fun `catalog certification and region defaults follow the Region preference`() {
        val builderVm = read("ui/addons/CatalogBuilderViewModel.kt")
        assertTrue(builderVm.contains("AppRegion.selected(getApplication())"))
        val repairs = read("data/tmdb/TmdbCacheRepairs.kt")
        assertTrue(repairs.contains("region = AppRegion.selected(context)"))
        val models = read("ui/addons/CatalogBuilderModels.kt")
        assertTrue(!models.contains("CATALOG_DEFAULT_CERTIFICATION_COUNTRY = \"US\""))
        assertTrue(models.contains("catalogCertificationCountryOptions(region: String)"))
        val custom = read("data/catalogs/CustomCatalog.kt")
        assertTrue(!custom.contains("CATALOG_DEFAULT_REGION = \"US\""))
        assertTrue(custom.contains("fun catalogDefaultRegion(context: Context)"))
        assertEquals("US", AppRegion.DEFAULT)
    }

    @Test
    fun `es de ja coverage is FULL once O2 detector proves zero visible literals`() {
        listOf("es", "de", "ja").forEach { code ->
            assertEquals(
                "$code flips to FULL with the passing O2 detector proof",
                AppLanguage.UiCoverage.FULL,
                AppLanguage.uiCoverage(code)
            )
        }
        assertEquals(AppLanguage.UiCoverage.FULL, AppLanguage.uiCoverage("en"))
    }
}
