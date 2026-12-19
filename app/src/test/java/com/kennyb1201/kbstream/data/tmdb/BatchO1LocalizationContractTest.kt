package com.kennyb1201.kbstream.data.tmdb

import com.kennyb1201.kbstream.ui.components.bidiSafeText
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch O1: TMDB metadata/artwork language resolution and the RTL helper.
 * English requests must stay byte-identical (null language is omitted and
 * artwork keeps "en,null"); non-English asks for profile/device language plus
 * English fallback and "<lang>,en,null" art.
 */
class BatchO1LocalizationContractTest {

    @Test
    fun `English keeps exact legacy request values`() {
        assertNull(TmdbLanguage.metadataLanguageFor("en"))
        assertNull(TmdbLanguage.metadataLanguageFor("en-US"))
        assertNull(TmdbLanguage.metadataLanguageFor(""))
        assertEquals("en,null", TmdbLanguage.imageLanguageFor("en"))
        assertEquals("en,null", TmdbLanguage.imageLanguageFor("en-GB"))
        assertEquals("en,null", TmdbLanguage.imageLanguageFor(null))
    }

    @Test
    fun `non-English asks for its language with English and textless art fallback`() {
        assertEquals("de-DE", TmdbLanguage.metadataLanguageFor("de-DE"))
        assertEquals("de,en,null", TmdbLanguage.imageLanguageFor("de-DE"))
        assertEquals("ar-EG", TmdbLanguage.metadataLanguageFor("ar-EG"))
        assertEquals("ar,en,null", TmdbLanguage.imageLanguageFor("ar-EG"))
        assertEquals("ja-JP", TmdbLanguage.metadataLanguageFor("ja-JP"))
        assertEquals("ja,en,null", TmdbLanguage.imageLanguageFor("ja-JP"))
    }

    @Test
    fun `only the resolver owns the literal en,null and the API uses defaults`() {
        val root = findSourceRoot()
        val files = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val literalFiles = files.filter { it.readText().contains("\"en,null\"") }
            .map { it.name }
        assertEquals(listOf("TmdbLanguage.kt"), literalFiles)
        val api = read("data/tmdb/TmdbApiService.kt")
        assertTrue(api.contains("TmdbLanguage.imageLanguage()"))
        assertTrue(api.contains("TmdbLanguage.metadataLanguage()"))
        val hero = read("data/tmdb/TmdbHeroArtworkRepository.kt")
        assertTrue(hero.contains("TmdbLanguage.imageLanguage()"))
        assertTrue(hero.contains("TmdbLanguage.configure(context)"))
        val repo = read("data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("TmdbLanguage.configure(appContext)"))
        assertTrue(repo.contains("TmdbLanguage.cacheTag()"))
    }

    @Test
    fun `RTL helper leaves English unchanged and isolates mixed RTL titles`() {
        assertEquals("Spider-Man", bidiSafeText("Spider-Man"))
        assertEquals("Breaking Bad (2008)", bidiSafeText("Breaking Bad (2008)"))
        val arabic = "\u0633\u0628\u0627\u064A\u062F\u0631 2"
        val wrapped = bidiSafeText(arabic)
        assertTrue(wrapped.contains(arabic))
        assertTrue(wrapped != arabic)
        // Device-locale resolution uses BCP-47 tags.
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("de-DE"))
            assertEquals("de-DE", Locale.getDefault().toLanguageTag())
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("ar-EG", Locale.getDefault().toLanguageTag())
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
