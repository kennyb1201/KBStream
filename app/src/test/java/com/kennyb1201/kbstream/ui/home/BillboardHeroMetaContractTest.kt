package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.Meta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure contract for the billboard/Spotlight meta line and the sanitized-year
 * fallback (spec 2026-12-17, F2/F3).
 */
class BillboardHeroMetaContractTest {

    @Test
    fun `two-line hero meta splits identity line from facts line`() {
        val lines = heroMetaLineTwoLines(
            year = "2024\u2013",
            status = "Ongoing",
            rating = "8.3",
            length = "8 Seasons \u00b7 164 Episodes",
            runtime = "1h 12min",
            genre = "Drama",
            type = "series"
        )
        assertEquals("\u2605 8.3 \u00b7 2024\u2013 \u00b7 Ongoing", lines.line1)
        assertEquals(
            "8 Seasons \u00b7 164 Episodes \u00b7 1h 12min \u00b7 Drama \u00b7 Series",
            lines.line2
        )
    }

    @Test
    fun `an absent status omits its segment without a double separator`() {
        val lines = heroMetaLineTwoLines(
            year = "2024",
            status = null,
            rating = "8.3",
            type = "movie"
        )
        assertEquals("\u2605 8.3 \u00b7 2024", lines.line1)
        assertEquals("Movie", lines.line2)
        assertFalse(lines.line1.contains("\u00b7  \u00b7"))
        assertFalse(lines.line2.contains("\u00b7  \u00b7"))
    }

    @Test
    fun `a blank status and blank other parts leave no gaps on either line`() {
        val lines = heroMetaLineTwoLines(
            year = "2024\u2013",
            status = "   ",
            rating = "8.3",
            type = "series"
        )
        assertEquals("\u2605 8.3 \u00b7 2024\u2013", lines.line1)
        assertEquals("Series", lines.line2)
        val empty = heroMetaLineTwoLines(
            year = null,
            status = null,
            rating = null,
            type = null
        )
        assertEquals("", empty.line1)
        assertEquals("", empty.line2)
    }

    @Test
    fun `line two drops genre then runtime then type but never the length`() {
        val long = heroMetaLineTwoLines(
            year = "2024\u2013",
            rating = "8.3",
            length = "12 Seasons \u00b7 264 Episodes",
            runtime = "1h 12min",
            genre = "Sci-Fi & Fantasy",
            type = "series",
            maxLine2 = 40
        )
        assertTrue("length never drops", long.line2.contains("12 Seasons \u00b7 264 Episodes"))
        assertFalse("genre drops first", long.line2.contains("Sci-Fi & Fantasy"))
        val tiny = heroMetaLineTwoLines(
            year = "2024\u2013",
            rating = "8.3",
            length = "12 Seasons \u00b7 264 Episodes",
            runtime = "1h 12min",
            genre = "Drama",
            type = "series",
            maxLine2 = 20
        )
        assertTrue("length still never drops", tiny.line2.contains("12 Seasons \u00b7 264 Episodes"))
        assertFalse("runtime and type drop after genre", tiny.line2.contains("runtime"))
        assertFalse(tiny.line2.contains("Series"))
    }

    @Test
    fun `sanitized year takes a four-digit year from a raw release date or add-on range`() {
        assertEquals("2024", sanitizedYear("2024-03-15"))
        assertEquals("2024", sanitizedYear("2024-2026"))
        assertEquals("2024", sanitizedYear("2024"))
        assertEquals(null, sanitizedYear(null))
        assertEquals(null, sanitizedYear("soon"))
    }

    @Test
    fun `spotlight fallback year is sanitized and never prints a raw calendar date`() {
        val meta = Meta(
            id = "tt1",
            type = "series",
            name = "Fixture Show",
            releaseInfo = "2024-03-15",
            runtime = "45min"
        )
        val unresolved = spotlightMetaLine(meta = meta)
        assertEquals("2024 \u00b7 45min \u00b7 Series", unresolved)
        assertFalse(unresolved.contains("2024-03-15"))
    }

    @Test
    fun `spotlight line carries resolved range and status in the shared order`() {
        val meta = Meta(
            id = "tt1",
            type = "series",
            name = "Fixture Show",
            releaseInfo = "2024",
            runtime = "45min",
            imdbRating = "8.3",
            genres = listOf("Drama")
        )
        assertEquals(
            "\u2605 8.3 \u00b7 2024\u2013 \u00b7 Ongoing \u00b7 45min \u00b7 Drama \u00b7 Series",
            spotlightMetaLine(
                meta = meta,
                seasonEpisodeCount = null,
                yearRange = "2024\u2013",
                statusLabel = "Ongoing"
            )
        )
        assertEquals(
            "\u2605 8.3 \u00b7 2024 \u00b7 45min \u00b7 Drama \u00b7 Series",
            spotlightMetaLine(
                meta = meta,
                seasonEpisodeCount = null,
                yearRange = null,
                statusLabel = null
            )
        )
    }

    @Test
    fun `billboard page carries formatted strings from the existing resolve`() {
        val source = readSource(
            "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        )
        val resolve = source.substringAfter("private suspend fun resolveBillboardPage")
            .substringBefore("private fun billboardPreviewMeta")
        assertTrue(
            "resolved page gets the formatted pair from its own detail",
            resolve.contains("yearRange = detail?.yearRangeFor(type)") &&
                resolve.contains("statusLabel = detail?.statusLabelFor(type)")
        )
        assertTrue(
            "the billboard line consumes the page's pair",
            readSource("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
                .contains("yearRange = page.yearRange") &&
                readSource("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
                    .contains("statusLabel = localizedHomeStatus(page.statusLabel)")
        )
    }
    @Test
    fun `old inline year and status copies are gone and every surface calls the formatter`() {
        val home = readSource("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        val detail = readSource("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        val mobileFacts = readSource(
            "com/kennyb1201/kbstream/ui/mobile/MobileDetailFacts.kt"
        )
        val spotlight = readSource("com/kennyb1201/kbstream/ui/home/SpotlightPreview.kt")
        listOf(home, detail, mobileFacts).forEach { source ->
            assertFalse(source.contains("formatSeriesYearRange"))
            assertFalse(source.contains("seriesStatusTag"))
            assertFalse(source.contains("returning series", ignoreCase = true))
            assertFalse(source.contains("isStillRunning"))
        }
        assertTrue(home.contains("seriesYearRange()") && home.contains("seriesStatusLabel()"))
        assertTrue(
            detail.contains("seriesYearRange()") && detail.contains("seriesStatusLabel()")
        )
        assertTrue(
            mobileFacts.contains("detail.seriesYearRange()") &&
                mobileFacts.contains("detail.seriesStatusLabel()")
        )
        assertTrue(spotlight.contains("sanitizedYear(meta.releaseInfo)"))
    }

    @Test
    fun `preview pages leave the resolved pair null and resolve keeps no detail reference`() {
        val models = readSource(
            "com/kennyb1201/kbstream/ui/home/HomeViewModelModels.kt"
        )
        val page = models.substringAfter("data class BillboardPage(")
            .substringBefore("\n)")
        assertTrue(page.contains("val yearRange: String? = null"))
        assertTrue(page.contains("val statusLabel: String? = null"))
        assertFalse(page.contains("TmdbDetail"))
    }
}

private fun readSource(relative: String): String {
    val sourceRoot = findSourceRoot()
    return java.io.File(sourceRoot, relative).readText()
}

private fun findSourceRoot(): java.io.File {
    val prefixes = listOf("", "app/")
    var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".")
        .absoluteFile
    while (dir != null) {
        prefixes.forEach { prefix ->
            val candidate = java.io.File(dir, "${prefix}src/main/java")
            if (candidate.isDirectory) return candidate
        }
        dir = dir.parentFile
    }
    throw AssertionError(
        "main source root not found walking up from " + System.getProperty("user.dir")
    )
}
