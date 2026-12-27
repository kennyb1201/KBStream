package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilldowns Batch B wiring contracts. The pure mapping and chip rules live in
 * [TmdbGenreTableTest]; these pin that every drilldown path and Search consume
 * that one table and that selected genre state stays canonical across language.
 */
class DrilldownsBatchBContractTest {

    private val sourceRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    @Test
    fun `search and every drilldown rail consume the one shared genre table`() {
        val picker = source("com/kennyb1201/kbstream/ui/search/PickerRules.kt")
        assertFalse(picker.contains("TMDB_GENRE_IDS"))
        assertFalse(picker.contains("TMDB_TV_GENRE_IDS"))
        assertTrue(picker.contains("genreIdForName("))

        val catalog = source("com/kennyb1201/kbstream/ui/search/SearchBrowseCatalog.kt")
        assertTrue(catalog.contains("CROSS_MEDIA_GENRES"))

        val railPages = source("com/kennyb1201/kbstream/data/tmdb/TmdbRailPages.kt")
        assertTrue(railPages.contains("genreRailMediaId(genreId, title)"))
        assertTrue(railPages.contains("discoverMovieByGenre( mediaGenreId,"))
        assertTrue(railPages.contains("discoverTvByGenre( mediaGenreId,"))
        assertFalse(railPages.contains("discoverMovieByGenre( genreId,"))
        assertFalse(railPages.contains("discoverTvByGenre( genreId,"))

        val repo = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("mergeBrowseGenres(movie, tv)"))
        assertTrue(repo.contains("crossGenreWithGenres(base, genreId, isTv)"))
        assertTrue(repo.contains("canonicalGenreVocabulary("))
    }

    @Test
    fun `selected genre identity is canonical and survives a language switch`() {
        listOf(
            "com/kennyb1201/kbstream/ui/studio/StudioViewModel.kt",
            "com/kennyb1201/kbstream/ui/decade/DecadeViewModel.kt"
        ).forEach { path ->
            val vm = source(path)
            assertTrue("$path must canonicalize the selected genre", vm.contains("canonicalGenreId"))
            assertTrue(vm.contains("_selectedGenreId.value = canonicalGenre"))
            assertTrue(
                "$path must clear the selected genre only on a profile switch",
                vm.contains("if (profileChanged) { currentGenreId = null _selectedGenreId.value = null }")
            )
        }

        val cache = source("com/kennyb1201/kbstream/data/tmdb/BrowseRailCache.kt")
        assertTrue(cache.contains("onChanged: (profileChanged: Boolean) -> Unit"))
        assertTrue(cache.contains("val profileChanged = profileId != lastProfileId"))
        assertTrue(cache.contains("onChanged(profileChanged)"))
    }

    @Test
    fun `tag route, view model and return key canonicalize genre identity`() {
        val tagVm = source("com/kennyb1201/kbstream/ui/tag/TagViewModel.kt")
        assertTrue(tagVm.contains("val canonicalId = if (isKeyword) id else canonicalGenreId(id)"))
        assertTrue(
            tagVm.contains("tmdbRepository.getByGenre(canonicalId, onSection, onFailedRails)")
        )

        val main = source("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("onOpenTagScreen"))
        assertTrue(main.contains("if (isKeyword) id else canonicalGenreId(id)"))
        assertTrue(main.contains("canonicalGenreId(shortcut.id)"))

        val returnFocus = source(
            "com/kennyb1201/kbstream/ui/browse/BrowseReturnFocus.kt"
        )
        assertTrue(
            returnFocus.contains(
                "\${if (isKeyword) id else canonicalGenreId(id)}"
            )
        )
    }
}
