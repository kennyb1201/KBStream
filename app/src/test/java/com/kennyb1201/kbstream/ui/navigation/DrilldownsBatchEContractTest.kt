package com.kennyb1201.kbstream.ui.navigation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch E — strings + language.
 *
 * Pins the drilldown language wiring, localized genre chips, resource-backed
 * copy and the count/eyebrow templates before French lands.
 */
class DrilldownsBatchEContractTest {

    private val api by lazy { source("data/tmdb/TmdbApiService.kt") }
    private val repo by lazy { source("data/tmdb/TmdbRepository.kt") }
    private val kbVm by lazy { source("ui/kb/KBFolderViewModel.kt") }
    private val studioVm by lazy { source("ui/studio/StudioViewModel.kt") }
    private val decadeVm by lazy { source("ui/decade/DecadeViewModel.kt") }
    private val tagVm by lazy { source("ui/tag/TagViewModel.kt") }

    // ── E1: KB discover/list language and cache scope ───────────────────

    @Test
    fun `KB list and discover requests carry the profile app language`() {
        val listSignature = api.substringAfter("suspend fun getListItems(")
            .substringBefore("): TmdbListDetailResponse")
        assertTrue(
            "TMDB list requests default to the rail/app language",
            listSignature.contains(
                "@Query(\"language\") language: String? = TmdbLanguage.railLanguageTag()"
            )
        )

        val discover = window(repo, "suspend fun discoverKB(", "}.results")
        assertTrue("discover captures the language once", discover.contains("val language = TmdbLanguage.railLanguageTag()"))
        assertTrue("discover cache key uses the captured language", discover.contains("languageTag = language"))
        assertEquals(
            "both discover media legs send the captured language",
            2,
            discover.split("language = language,").size - 1
        )

        val list = window(repo, "suspend fun getKBListItems(", "suspend fun getKeywordItems(")
        assertTrue("list cache key is partitioned per page/profile/kids/language", list.contains("KBListPageKey"))
        assertTrue(list.contains("profileId = ProfileManager.activeProfile.value?.id"))
        assertTrue(list.contains("kidsCeiling = kidsMaxAge()"))
        assertTrue(list.contains("languageTag = language"))
        assertTrue(
            "the list request sends the captured language explicitly",
            list.contains("api.getListItems(listId, apiKey, page, language = language)")
        )
    }

    @Test
    fun `discover rail and collection caches partition by profile, kids and language`() {
        val rail = window(repo, "private suspend fun cachedRailPage(", "private val collectionCache")
        assertTrue(rail.contains("val profileId = ProfileManager.activeProfile.value?.id"))
        assertTrue(rail.contains("val kidsCeiling = kidsMaxAge()"))
        assertTrue(rail.contains("|lang="))
        assertTrue(rail.contains("p=") && rail.contains("k="))

        val collection = window(repo, "private suspend fun cachedCollectionRaw(", "suspend fun getCollection(")
        assertTrue(collection.contains("val profileId = ProfileManager.activeProfile.value?.id"))
        assertTrue(collection.contains("kidsCeiling = kidsMaxAge()"))
        assertTrue(collection.contains("|p=" + "\${profileId ?: \"-\"}"))
        assertTrue(collection.contains("collectionCache[collectionId]"))
    }

    @Test
    fun `an open KB folder observes a language scope change and reloads`() {
        val observer = window(kbVm, "private fun observeProfileSwitches()", "private fun dropForProfileSwitch()")
        assertTrue(
            "the VM listens to the locale arrival tick as well as profile switches",
            observer.contains("AppLanguage.localeArrivals.collect")
        )
        assertTrue(observer.contains("BrowseRailCache.currentScopeKey()"))
        assertTrue(observer.contains("dropForProfileSwitch()"))
        assertTrue(kbVm.contains("dropForProfileSwitch()"))
    }

    // ── E2: genre chips use the localized list, canonical ids stay ──────

    @Test
    fun `studio and decade genre chips load the localized genre list`() {
        listOf("Studio" to studioVm, "Decade" to decadeVm).forEach { (name, vm) ->
            assertTrue(
                "$name uses the profile's app language",
                vm.contains("AppLanguage.uiLanguageTag(getApplication<Application>())")
            )
            assertTrue(
                "$name asks for the localized genre list",
                vm.contains("tmdbRepository.getLocalizedBrowseGenres(language)")
            )
            assertTrue(
                "$name keeps the English list as the failure fallback",
                vm.contains("?: tmdbRepository.getBrowseGenres()")
            )
            assertTrue(
                "$name keeps the kids genre filter on canonical ids",
                vm.contains("KIDS_GENRES.mapTo(HashSet()) { it.id }")
            )
        }
    }

    // ── E3: hardcoded copy extracted, rail titles localized ─────────────

    @Test
    fun `drilldown sources have no remaining hardcoded user-visible literals`() {
        val all = UI_FILES.associateWith { code(source(it)) }
        val forbidden = listOf(
            "\"Untitled\"",
            "\"Show as Rails\"",
            "\"Open in Grid\"",
            "\"Use this collection's own layout again\"",
            "\"Browse this whole collection as a poster grid\"",
            "\"Open this title's detail page\"",
            "\"Collection movie\"",
            "\"This collection lists no movies yet.\"",
            "\"Nothing to show here yet.\"",
            "\"Nothing to show here.\"",
            "\"Every title here is hidden.\"",
            "\"UNHIDE ALL\"",
            "\"TRY AGAIN\"",
            "\"RETRY\"",
            "\"Loading…\"",
            "\"No titles\"",
            "\"1 title\"",
            "\"Couldn't load this folder.\"",
            "\"Couldn't find this collection.\"",
            "\"Failed to load studio\"",
            "\"Failed to load tag\"",
            "\"Failed to load decade\"",
            "\"Nothing found for ",
            "\"Streaming Service\"",
            "\"Production Company\"",
            "\"Keyword\"",
            "\"Genre\"",
            "\"Decade\"",
            "\"7+\"",
            "\"8+\"",
            "\"2020s\"",
            "\"2010s\"",
            "\"≤ 2009\"",
            "\"Error: ${'$'}{refreshState.error.message}\"",
            "refreshState.error.message",
            "e.message ?:"
        )
        all.forEach { (path, src) ->
            forbidden.forEach { literal ->
                assertFalse(
                    "$path still hardcodes a user-visible literal: $literal",
                    src.contains(literal)
                )
            }
        }
    }

    @Test
    fun `curated localized errors replace raw exception text`() {
        listOf("Studio" to studioVm, "Tag" to tagVm, "Decade" to decadeVm).forEach { (name, vm) ->
            assertTrue(
                "$name paints the curated localized page error",
                vm.contains("R.string.browse_load_failed")
            )
        }
        val gridTv = code(source("ui/home/CatalogGridScreen.kt"))
        val gridPhone = code(source("ui/mobile/CatalogGridScreenMobile.kt"))
        assertTrue(gridTv.contains("R.string.catalog_load_failed"))
        assertTrue(gridPhone.contains("R.string.catalog_load_failed"))
        assertTrue(gridPhone.contains("R.string.action_try_again"))
        assertTrue(gridPhone.contains("loading = true"))
    }

    @Test
    fun `rail titles display localized names while identity stays canonical`() {
        val labels = code(source("ui/components/BrowseRailLabels.kt"))
        listOf(
            "ORIGINALS · SERIES · RECENT",
            "ORIGINALS · SERIES · POPULAR",
            "ORIGINALS · SERIES · TOP RATED",
            "ORIGINALS · MOVIES · RECENT",
            "ORIGINALS · MOVIES · POPULAR",
            "ORIGINALS · MOVIES · TOP RATED"
        ).forEach { title ->
            assertTrue("the ORIGINALS title is localized: $title", labels.contains("\"$title\""))
        }
        assertTrue(labels.contains("R.string.browse_rail_originals_series_recent"))
        assertTrue(labels.contains("R.string.browse_rail_originals_movies_top_rated"))

        val layouts = code(source("ui/kb/KBFolderLayouts.kt"))
        assertTrue(layouts.contains("val localizedTitle = localizedRailTitle(rail.title)"))
        assertTrue(layouts.contains("label = localizedRailTitle(rail.title)"))
        assertTrue(layouts.contains("R.string.media_type_movie"))
        assertTrue(layouts.contains("R.string.media_type_series"))

        listOf(
            "ui/studio/StudioScreen.kt",
            "ui/decade/DecadeScreen.kt",
            "ui/tag/TagScreen.kt",
            "ui/mobile/BrowseSectionsMobile.kt"
        ).forEach { path ->
            assertTrue(
                "$path localizes the displayed rail title",
                code(source(path)).contains("localizedRailTitle(section.title)")
            )
        }
    }

    // ── E4: count and eyebrow templates ─────────────────────────────────

    @Test
    fun `collection count templates name filtered versus total and paint on both screens`() {
        val tv = code(source("ui/collection/CollectionScreen.kt"))
        val phone = code(source("ui/mobile/CollectionScreenMobile.kt"))
        listOf("TV" to tv, "phone" to phone).forEach { (name, src) ->
            assertTrue("$name uses the filtered count template", src.contains("R.string.collection_movie_count_filtered"))
            assertTrue("$name uses the total count template", src.contains("R.plurals.collection_movie_count_total"))
            assertTrue(
                "$name passes the unfiltered collection total (Drilldowns F4)",
                src.contains("totalCount = collectionTotal")
            )
        }
        val studioMobile = code(source("ui/mobile/StudioScreenMobile.kt"))
        listOf(
            "R.string.app_streaming_service",
            "R.string.app_production_company",
            "R.string.app_network"
        ).forEach { key ->
            assertTrue("phone studio eyebrow uses $key", studioMobile.contains(key))
        }
        val studioTv = code(source("ui/studio/StudioScreen.kt"))
        assertTrue(studioTv.contains("R.string.app_streaming_service"))
        assertTrue(studioTv.contains("R.string.app_production_company"))
        assertTrue(studioTv.contains("R.string.app_network"))
    }

    // ── resources: en/es/de/ja parity, French absent ────────────────────

    @Test
    fun `new drilldown strings exist in en, es, de and ja with no French`() {
        val locales = listOf("values", "values-es", "values-de", "values-ja")
        val keys = mutableMapOf<String, Set<String>>()
        val values = mutableMapOf<String, Map<String, String>>()
        locales.forEach { loc ->
            val xml = resFile(loc).readText()
            keys[loc] = resourceKeys(xml)
            values[loc] = resourceValues(xml)
        }
        val base = keys.getValue("values")
        locales.drop(1).forEach { loc ->
            assertEquals("locale keys must match English: $loc", base, keys.getValue(loc))
        }
        NEW_KEYS.forEach { key ->
            locales.forEach { loc ->
                assertTrue("missing $key in $loc", keys.getValue(loc).contains(key))
                assertFalse("blank $key in $loc", values.getValue(loc).getValue(key).isBlank())
            }
        }
        TRANSLATED_KEYS.forEach { key ->
            val english = values.getValue("values").getValue(key)
            listOf("values-es", "values-de", "values-ja").forEach { loc ->
                assertTrue(
                    "$loc must not fall back to English for $key",
                    english != values.getValue(loc).getValue(key)
                )
            }
        }
        assertFalse(
            "French must not have been added before its batch",
            File(resRoot(), "values-fr").exists()
        )
    }

    // ── plumbing ────────────────────────────────────────────────────────

    private fun source(path: String): String = sourceFile(path).readText()

    private fun sourceFile(path: String): File = File(mainRoot(), path)

    private fun window(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing marker: $start", from >= 0)
        val to = source.indexOf(end, from + start.length)
        assertTrue("missing marker: $end", to > from)
        return source.substring(from, to)
    }

    private fun code(source: String): String =
        source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//.*"), "")

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun resRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "resource root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun resFile(locale: String): File =
        File(resRoot(), "$locale/strings.xml").also {
            assertTrue("strings missing: $it", it.isFile)
        }

    private fun resourceKeys(xml: String): Set<String> =
        Regex("<(?:string|plurals)\\s+name=\"([^\"]+)\"").findAll(xml)
            .map { it.groupValues[1] }
            .toSet()

    private fun resourceValues(xml: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        Regex("<string\\s+name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .forEach { out[it.groupValues[1]] = it.groupValues[2] }
        Regex("<plurals\\s+name=\"([^\"]+)\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .forEach { out[it.groupValues[1]] = it.groupValues[2] }
        return out
    }

    private companion object {
        val UI_FILES = listOf(
            "ui/kb/KBFolderScreen.kt",
            "ui/kb/KBFolderViewModel.kt",
            "ui/kb/KBFolderLayouts.kt",
            "ui/kb/KBFolderStatusRules.kt",
            "ui/mobile/KBFolderScreenMobile.kt",
            "ui/mobile/CatalogGridScreenMobile.kt",
            "ui/home/CatalogGridScreen.kt",
            "ui/mobile/CollectionScreenMobile.kt",
            "ui/collection/CollectionScreen.kt",
            "ui/mobile/StudioScreenMobile.kt",
            "ui/studio/StudioScreen.kt",
            "ui/studio/StudioViewModel.kt",
            "ui/mobile/TagScreenMobile.kt",
            "ui/tag/TagScreen.kt",
            "ui/tag/TagViewModel.kt",
            "ui/mobile/DecadeScreenMobile.kt",
            "ui/decade/DecadeScreen.kt",
            "ui/decade/DecadeViewModel.kt",
            "ui/mobile/BrowseSectionsMobile.kt",
            "ui/components/BrowseRailLabels.kt",
            "ui/collection/CollectionViewModel.kt"
        )

        val NEW_KEYS = listOf(
            "media_type_movie",
            "media_type_series",
            "kb_show_as_rails",
            "kb_use_collection_layout_again",
            "kb_browse_collection_as_poster_grid",
            "kb_folder_nothing_here_yet",
            "kb_folder_not_found",
            "kb_folder_load_failed",
            "kb_folder_empty_named",
            "kb_folder_title_fallback",
            "kb_folder_no_titles",
            "kb_folder_title_count",
            "catalog_load_failed",
            "browse_load_failed",
            "collection_movie_fallback",
            "browse_rail_originals_series_recent",
            "browse_rail_originals_series_popular",
            "browse_rail_originals_series_top_rated",
            "browse_rail_originals_movies_recent",
            "browse_rail_originals_movies_popular",
            "browse_rail_originals_movies_top_rated",
            "tag_rating_7_plus",
            "tag_rating_8_plus",
            "tag_year_2020s",
            "tag_year_2010s",
            "tag_year_before_2010",
            "collection_movie_count_filtered",
            "collection_movie_count_total"
        )

        val TRANSLATED_KEYS = listOf(
            "media_type_movie",
            "media_type_series",
            "kb_show_as_rails",
            "kb_use_collection_layout_again",
            "kb_browse_collection_as_poster_grid",
            "kb_folder_nothing_here_yet",
            "kb_folder_not_found",
            "kb_folder_load_failed",
            "kb_folder_empty_named",
            "kb_folder_title_fallback",
            "kb_folder_no_titles",
            "kb_folder_title_count",
            "catalog_load_failed",
            "browse_load_failed",
            "collection_movie_fallback",
            "browse_rail_originals_series_recent",
            "browse_rail_originals_series_popular",
            "browse_rail_originals_series_top_rated",
            "browse_rail_originals_movies_recent",
            "browse_rail_originals_movies_popular",
            "browse_rail_originals_movies_top_rated",
            "tag_year_2020s",
            "tag_year_2010s",
            "tag_year_before_2010",
            "collection_movie_count_filtered",
            "collection_movie_count_total"
        )
    }
}
