package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C: one bounded `detail.ratings:` line, counts and S/E only. */
class DetailRatingsDiagnosticsTest {

    private fun snap(
        source: String = "imdb",
        seasons: Int = 4,
        cells: Int = 37,
        scored: Int = 31,
        focusedSeason: Int = 4,
        focusedEpisode: Int = 10
    ) = DetailRatingsSnapshot(
        source = source,
        seasons = seasons,
        cells = cells,
        scored = scored,
        focusedSeason = focusedSeason,
        focusedEpisode = focusedEpisode
    )

    @Test
    fun `no line exists before the Ratings tab opens`() {
        DetailRatingsDiagnostics.reset()
        assertNull(DetailRatingsDiagnostics.line())
    }

    @Test
    fun `the line carries source, counts and focused S E only`() {
        DetailRatingsDiagnostics.reset()
        DetailRatingsDiagnostics.record(snap())
        assertEquals(
            "detail.ratings: source=imdb seasons=4 cells=37 scored=31 focused=S4E10",
            DetailRatingsDiagnostics.line()
        )
    }

    @Test
    fun `mal source and unknown focus are named honestly`() {
        DetailRatingsDiagnostics.reset()
        DetailRatingsDiagnostics.record(
            snap(source = "MAL", focusedSeason = -1, focusedEpisode = -1)
        )
        assertEquals(
            "detail.ratings: source=mal seasons=4 cells=37 scored=31 focused=none",
            DetailRatingsDiagnostics.line()
        )
    }

    @Test
    fun `counts are bounded and scored cannot exceed cells`() {
        DetailRatingsDiagnostics.reset()
        DetailRatingsDiagnostics.record(
            snap(
                source = "tmdb",
                seasons = -2,
                cells = 5,
                scored = 99,
                focusedSeason = 0,
                focusedEpisode = 2
            )
        )
        val line = DetailRatingsDiagnostics.line()!!
        assertTrue(line.startsWith("detail.ratings: source=none seasons=0 cells=5 scored=5"))
        assertTrue(line.endsWith("focused=S0E2"))
        assertEquals("one line only", 1L, line.lines().size.toLong())
    }

    @Test
    fun `the report includes the ratings line`() {
        val diagnostics = File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        ).readText()
        assertTrue(
            diagnostics.contains("DetailRatingsDiagnostics.line()?.let { report.appendLine(it) }")
        )
    }

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
