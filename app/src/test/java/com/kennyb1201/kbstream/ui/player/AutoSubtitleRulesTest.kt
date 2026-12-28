package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.addon.SubtitleEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which OpenSubtitles hit gets attached without a press.
 *
 * The mistakes worth pinning: drawing a mis-tagged row in the wrong language
 * while a right one sat below it, drawing a FOREIGN track at all when the
 * viewer's language is simply not in the results (an automatic fetch must not
 * put another language over the picture - the picker still lists everything),
 * and picking anything but the most downloaded hit when there is no language
 * to match on.
 */
class AutoSubtitleRulesTest {

    private fun hit(id: Long, language: String, downloads: Int) =
        SubtitleSearchResult(
            fileId = id,
            fileName = "sub-$id.srt",
            language = language,
            downloads = downloads
        )

    @Test
    fun `a language match beats a more downloaded foreign row`() {
        val results = listOf(
            hit(1, "es", downloads = 5000),
            hit(2, "en", downloads = 10)
        )
        assertEquals(2L, AutoSubtitleRules.pick(results, "en")?.fileId)
    }

    @Test
    fun `a regional tag still matches on the language stem`() {
        val results = listOf(
            hit(1, "en-US", downloads = 1),
            hit(2, "fr", downloads = 900)
        )
        assertEquals(1L, AutoSubtitleRules.pick(results, "en-GB")?.fileId)
    }

    @Test
    fun `with no preferred language the most downloaded row wins`() {
        val results = listOf(
            hit(1, "en", downloads = 10),
            hit(2, "fr", downloads = 900)
        )
        assertEquals(2L, AutoSubtitleRules.pick(results, "")?.fileId)
    }

    @Test
    fun `with no language match nothing is attached`() {
        // The preferred language is absent from the results: attaching the
        // most-downloaded row here put Portuguese subtitles over an English
        // release. The picker is still the manual route, so a null costs the
        // viewer nothing they cannot ask for.
        val results = listOf(
            hit(1, "es", downloads = 30),
            hit(2, "pt", downloads = 800)
        )
        assertNull(AutoSubtitleRules.pick(results, "en"))
    }

    @Test
    fun `among matching rows the most downloaded one wins`() {
        // "Preferring a language match, then downloads": the language narrows
        // the field, and downloads pick inside it - not the first row the API
        // happened to list.
        val results = listOf(
            hit(1, "en-GB", downloads = 12),
            hit(2, "en", downloads = 640),
            hit(3, "es", downloads = 5000)
        )
        assertEquals(2L, AutoSubtitleRules.pick(results, "en")?.fileId)
    }

    @Test
    fun `an empty result set yields nothing`() {
        assertNull(AutoSubtitleRules.pick(emptyList(), "en"))
    }

    @Test
    fun `a forced row never auto-wins over a regular row`() {
        val results = listOf(
            SubtitleSearchResult(1L, "Show.S02E05.forced.srt", "en", 50_000, foreignPartsOnly = true),
            SubtitleSearchResult(2L, "Show.S02E05.srt", "en", 100)
        )
        assertEquals(2L, AutoSubtitleRules.pick(results, "en")?.fileId)
    }

    @Test
    fun `machine or ai translated only results attach nothing`() {
        val mt = listOf(
            SubtitleSearchResult(1L, "Show.S02E05.srt", "en", 900, machineTranslated = true)
        )
        val ai = listOf(
            SubtitleSearchResult(2L, "Show.S02E05.srt", "en", 900, aiTranslated = true)
        )
        assertNull(AutoSubtitleRules.pick(mt, "en"))
        assertNull(AutoSubtitleRules.pick(ai, "en"))
    }

    @Test
    fun `regular beats SDH until the hearing preference owns it`() {
        val results = listOf(
            SubtitleSearchResult(1L, "Show.S02E05.sdh.srt", "en", 9_000, hearingImpaired = true),
            SubtitleSearchResult(2L, "Show.S02E05.srt", "en", 10)
        )
        assertEquals(2L, AutoSubtitleRules.pick(results, "en")?.fileId)
    }

    @Test
    fun `fps matched regular beats a higher-download fps mismatch`() {
        val results = listOf(
            SubtitleSearchResult(1L, "Show.S02E05.25fps.srt", "en", 9_000, fps = 25.0),
            SubtitleSearchResult(2L, "Show.S02E05.24fps.srt", "en", 20, fps = 23.976)
        )
        assertEquals(
            2L,
            AutoSubtitleRules.pick(results, "en", expectedFps = 24.0)?.fileId
        )
    }

    @Test
    fun `release match breaks the tie before downloads`() {
        val results = listOf(
            SubtitleSearchResult(1L, "other.srt", "en", 9_000, release = "Show.2020.WEB-DL"),
            SubtitleSearchResult(2L, "mine.srt", "en", 20, release = "Show.2020.BluRay")
        )
        assertEquals(
            2L,
            AutoSubtitleRules.pick(
                results,
                "en",
                expectedRelease = "Addon • Show.2020.BluRay"
            )?.fileId
        )
    }

    @Test
    fun `addon offers rank exact language and regular tracks before forced or foreign ones`() {
        val offers = listOf(
            SubtitleEntry(url = "https://a.test/es.srt", lang = "es", label = "Spanish"),
            SubtitleEntry(url = "https://a.test/en-forced.srt", lang = "en", label = "English forced"),
            SubtitleEntry(url = "https://a.test/en-us.srt", lang = "en-US", label = "English"),
            SubtitleEntry(url = "https://a.test/en.srt", lang = "en", label = "English")
        )
        val ranked = AutoSubtitleRules.rankAddonOffers(offers, "en")
        assertEquals(
            "exact language regular track leads, then regional, then forced; foreign language is excluded",
            listOf("https://a.test/en.srt", "https://a.test/en-us.srt", "https://a.test/en-forced.srt"),
            ranked.map { it.url }
        )
    }

    @Test
    fun `addon offers with no matching language return empty so no foreign track is tried`() {
        val offers = listOf(SubtitleEntry(url = "https://a.test/es.srt", lang = "es", label = "Spanish"))
        assertEquals(emptyList<SubtitleEntry>(), AutoSubtitleRules.rankAddonOffers(offers, "en"))
    }

    @Test
    fun `addon offers prefer SDH over commentary and machine translation within the language`() {
        val offers = listOf(
            SubtitleEntry(url = "https://a.test/commentary.srt", lang = "en", label = "English commentary"),
            SubtitleEntry(url = "https://a.test/sdh.srt", lang = "en", label = "English SDH"),
            SubtitleEntry(url = "https://a.test/mt.srt", lang = "en", label = "English machine translated")
        )
        val ranked = AutoSubtitleRules.rankAddonOffers(offers, "en")
        assertEquals("https://a.test/sdh.srt", ranked.first().url)
        assertEquals("https://a.test/mt.srt", ranked.last().url)
    }
}
