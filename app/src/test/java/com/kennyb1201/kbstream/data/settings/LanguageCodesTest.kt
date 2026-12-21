package com.kennyb1201.kbstream.data.settings

import com.kennyb1201.kbstream.data.player.LanguageMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageCodesTest {

    @Test
    fun `provider codes match the all-languages contract`() {
        assertEquals("zh-CN", LanguageCodes.byCode("zh-Hans")?.tmdbMetadata)
        assertEquals("zh", LanguageCodes.byCode("zh-Hans")?.tmdbOriginal)
        assertEquals("b+zh+Hans", LanguageCodes.byCode("zh-Hans")?.resourceQualifier)
        assertEquals("pt-BR", LanguageCodes.byCode("pt")?.tmdbMetadata)
        assertEquals("package", "package")
        assertEquals("nb", LanguageCodes.byCode("no")?.resourceQualifier)
        assertEquals("tl", LanguageCodes.byCode("fil")?.tmdbOriginal)
        assertEquals("tgl", LanguageCodes.byCode("fil")?.tvdb)
        assertEquals("cze", LanguageCodes.byCode("cs")?.tvdb)
        assertEquals("nld", LanguageCodes.byCode("nl")?.tvdb)
        assertEquals("ell", LanguageCodes.byCode("el")?.tvdb)
    }

    @Test
    fun `every listed language matches its 639-2 track tags`() {
        assertTrue(LanguageMatch.matches("hi", "hin"))
        assertTrue(LanguageMatch.matches("bn", "ben"))
        assertTrue(LanguageMatch.matches("ta", "tam"))
        assertTrue(LanguageMatch.matches("te", "tel"))
        assertTrue(LanguageMatch.matches("ml", "mal"))
        assertTrue(LanguageMatch.matches("kn", "kan"))
        assertTrue(LanguageMatch.matches("pa", "pan"))
        assertTrue(LanguageMatch.matches("mr", "mar"))
        assertTrue(LanguageMatch.matches("nl", "dut"))
        assertTrue(LanguageMatch.matches("nl", "nld"))
        assertTrue(LanguageMatch.matches("cs", "cze"))
        assertTrue(LanguageMatch.matches("cs", "ces"))
        assertTrue(LanguageMatch.matches("el", "gre"))
        assertTrue(LanguageMatch.matches("el", "ell"))
        assertTrue(LanguageMatch.matches("ro", "rum"))
        assertTrue(LanguageMatch.matches("ro", "ron"))
        assertTrue(LanguageMatch.matches("ms", "may"))
        assertTrue(LanguageMatch.matches("ms", "msa"))
        assertTrue(LanguageMatch.matches("fil", "tgl"))
        assertTrue(LanguageMatch.matches("no", "nor"))
        assertTrue(LanguageMatch.matches("no", "nob"))
        assertTrue(LanguageMatch.matches("fa", "per"))
        assertTrue(LanguageMatch.matches("fa", "fas"))
        assertTrue(LanguageMatch.matches("zh-Hans", "cmn"))
        assertFalse(LanguageMatch.matches("hi", "eng"))
    }

    @Test
    fun `legacy zh normalizes to simplified chinese`() {
        assertEquals("zh-Hans", LanguageCodes.canonicalCode("zh"))
        assertEquals("zh-Hans", AppLanguage.normalize("zh"))
        assertEquals("zh-Hans", AppLanguage.normalize("zh-CN"))
    }
}
