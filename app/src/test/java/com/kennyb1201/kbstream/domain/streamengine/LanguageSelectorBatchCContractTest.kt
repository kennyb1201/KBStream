package com.kennyb1201.kbstream.domain.streamengine

import com.kennyb1201.kbstream.data.addon.Stream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C invariant: Auto/English ranking is byte-identical before and after
 * generalization; an explicit Spanish preference promotes Spanish-declared
 * rows over non-preferred dubs and demotes English-only rows with the same
 * tier math English applies to foreign rows today.
 */
class LanguageSelectorBatchCContractTest {

    private fun row(id: String, title: String) = Stream(
        name = id,
        title = title,
        url = "https://example.com/$id"
    )

    @Test
    fun `Auto and explicit English rank identically and keep legacy notices`() {
        val streams = listOf(
            row("foreign", "Show.S01E01.1080p.WEB-DL.SPANISH"),
            row("english", "Show.S01E01.1080p.WEB-DL.ENG"),
            row("silent", "Show.S01E01.1080p.WEB-DL"),
            row("dub", "Show.S01E01.1080p.DUBBED.PL"),
            row("dual", "Show S01E01 [Hindi & English] Dual Audio")
        )
        val auto = StreamRanker.rank(streams, preferredLanguage = "")
        val legacy = StreamRanker.rank(streams, preferredLanguage = "en")
        val english = StreamRanker.rank(streams, preferredLanguage = "en")
        assertEquals(legacy.map { it.url }, auto.map { it.url })
        assertEquals(legacy.map { it.url }, english.map { it.url })

        val englishRow = streams.first { it.name == "english" }
        assertEquals(StreamRanker.LANG_ENGLISH, StreamRanker.languageClass(englishRow, ""))
        assertEquals(StreamRanker.LANG_ENGLISH, StreamRanker.languageClass(englishRow, "en"))
        assertEquals("eng", StreamRanker.languageEvidence(englishRow, "en"))
        assertFalse(StreamRanker.isKnownBadStream(englishRow, "en"))

        val foreignRow = streams.first { it.name == "foreign" }
        assertEquals(StreamRanker.LANG_FOREIGN, StreamRanker.languageClass(foreignRow, "en"))
        assertTrue(StreamRanker.isKnownBadStream(foreignRow, "en"))

        assertTrue(StreamRanker.declaresEnglishAudio("Show.S01E01.1080p.ENG"))
        assertTrue(StreamRanker.declaresPreferredAudio("Show S01E01 [Hindi & English] Dual Audio", "en"))
        assertFalse(StreamRanker.declaresEnglishAudio("Show.S01E01.1080p.SPANISH"))
        assertTrue(StreamRanker.declaresPreferredAudio("Show.S01E01.1080p.SPANISH", "es"))
    }

    @Test
    fun `Spanish promotes Spanish-declared sources over non-preferred dubs`() {
        val spanish = row("spanish", "Show.S01E01.1080p.WEB-DL.SPANISH")
        val spanishDual = row("dual", "Show S01E01 [Español & English] Dual Audio")
        val english = row("english", "Show.S01E01.1080p.WEB-DL.ENG")
        val polishDub = row("polish", "Show.S01E01.1080p.DUBBED.PL")

        assertEquals(StreamRanker.LANG_ENGLISH, StreamRanker.languageClass(spanish, "es"))
        assertEquals(StreamRanker.LANG_DUB, StreamRanker.languageClass(spanishDual, "es"))
        assertEquals(StreamRanker.LANG_FOREIGN, StreamRanker.languageClass(english, "es"))
        assertEquals(StreamRanker.LANG_FOREIGN, StreamRanker.languageClass(polishDub, "es"))
        assertFalse(StreamRanker.isKnownBadStream(spanish, "es"))
        assertTrue(StreamRanker.isKnownBadStream(english, "es"))
        assertEquals("es", StreamRanker.languageEvidence(spanish, "es"))

        val ranked = StreamRanker.rank(
            listOf(polishDub, english, spanish, spanishDual),
            preferredLanguage = "es"
        )
        assertEquals(
            "the Spanish-declared honest row heads the list ahead of dubs and sunk rows",
            "https://example.com/spanish",
            ranked.first().url
        )
        assertTrue(
            "the English-only row is sunk under Spanish just as a Spanish-only row is under English",
            ranked.indexOf(english) > ranked.indexOf(spanish)
        )
        val explain = StreamRanker.explain(
            spanishDual,
            preferredLanguage = "es"
        )
        assertTrue(explain.contains("es-bearing"))
    }

    @Test
    fun `ranker language parameters and call-site wiring are present`() {
        val ranker = read("domain/streamengine/StreamRanker.kt")
        // Batch A4: no ranker entry point defaults the profile language to en.
        assertFalse(ranker.contains("preferredLanguage: String = \"en\""))
        assertTrue(ranker.contains("fun declaresPreferredAudio("))
        assertTrue(ranker.contains("fun languageClass(stream: Stream, preferredLanguage: String)"))
        assertTrue(ranker.contains("fun normalizePreferredLanguage"))
        assertTrue(ranker.contains("PREFERRED_AUDIO_ALIASES"))
        val claims = read("domain/streamengine/AudioLanguageClaims.kt")
        assertFalse(claims.contains("preferredLanguage: String = \"en\""))
        assertTrue(claims.contains("canonical != preferred"))
        val preference = read("domain/streamengine/SourceAddonPreference.kt")
        assertFalse(preference.contains("preferredLanguage: String = \"en\""))
        val cachePromotion = read("domain/streamengine/CachedInstantPromotion.kt")
        assertFalse(cachePromotion.contains("preferredLanguage: String = \"en\""))
        val vm = read("ui/streams/StreamsViewModel.kt")
        assertTrue(vm.contains("preferredLanguage = AppLanguage.preferredContentLanguage(getApplication())"))
        val context = read("data/player/EpisodeSchemeStore.kt")
        assertTrue(context.contains("preferredLanguage = AppLanguage.preferredContentLanguage(context)"))
        val mpv = read("ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("preferredContentLanguage(this)"))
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
