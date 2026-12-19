package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D (spec 2026-12-18): the bounded `detail.tags:` line for the last
 * Detail open. Counts and controlled tokens only - never a keyword name.
 */
class DetailTagsDiagnosticsTest {

    private fun snap(
        genres: Int = 3,
        resolved: Int = 2,
        unresolved: Int = 1,
        keywords: Int = 4,
        source: String = "mem",
        completeness: String = "full",
        tab: String = "episodes",
        kids: Boolean = false,
        parked: Boolean = false,
        synthetic: Boolean = false,
        genreSrc: String = "tmdb",
        detailGenres: Int = 3,
        metaGenres: Int = 2
    ) = DetailTagsSnapshot(
        genres = genres,
        resolved = resolved,
        unresolved = unresolved,
        keywords = keywords,
        source = source,
        completeness = completeness,
        tab = tab,
        kids = kids,
        parked = parked,
        synthetic = synthetic,
        genreSrc = genreSrc,
        detailGenres = detailGenres,
        metaGenres = metaGenres
    )

    @Test
    fun `no line exists before a Detail page opens`() {
        DetailTagsDiagnostics.reset()
        assertNull(DetailTagsDiagnostics.line())
    }

    @Test
    fun `the line carries the requested fields and counts only`() {
        DetailTagsDiagnostics.reset()
        DetailTagsDiagnostics.record(snap())
        assertEquals(
            "detail.tags: genres=3 resolved=2 unresolved=1 keywords=4 " +
                "source=mem completeness=full tab=episodes kids=false " +
                "parked=false synthetic=false genreSrc=tmdb detailGenres=3 metaGenres=2",
            DetailTagsDiagnostics.line()
        )
    }

    @Test
    fun `parked rail fallback and kids are named honestly`() {
        DetailTagsDiagnostics.reset()
        DetailTagsDiagnostics.record(
            snap(
                keywords = 0,
                source = "disk",
                completeness = "rail",
                kids = true,
                parked = true,
                genreSrc = "meta"
            )
        )
        val line = DetailTagsDiagnostics.line()!!
        assertTrue(line.contains("completeness=rail"))
        assertTrue(line.contains("parked=true"))
        assertTrue(line.contains("kids=true"))
        assertTrue(line.contains("keywords=0"))
        assertTrue(line.contains("source=disk"))
        assertTrue(line.contains("genreSrc=meta"))
    }

    @Test
    fun `the line is bounded and overwritten per open`() {
        DetailTagsDiagnostics.reset()
        DetailTagsDiagnostics.record(
            snap(
                genres = -4,
                resolved = Int.MAX_VALUE,
                unresolved = Int.MAX_VALUE,
                keywords = 999_999_999,
                source = "weird\nsource",
                completeness = "not-a-tag",
                tab = "bad\ntab",
                genreSrc = "other",
                detailGenres = 999_999_999,
                metaGenres = Int.MAX_VALUE
            )
        )
        val line = DetailTagsDiagnostics.line()!!
        assertFalse("single line only", line.contains("\n"))
        assertTrue("counts are clamped", line.contains("genres=0"))
        assertTrue(line.contains("resolved=999999"))
        assertTrue(line.contains("keywords=999999"))
        assertTrue(line.contains("source=none"))
        assertTrue(line.contains("completeness=none"))
        assertTrue(line.contains("tab=none"))
        assertTrue(line.contains("genreSrc=none"))
        assertTrue(line.contains("detailGenres=999999"))
        assertTrue(line.contains("metaGenres=999999"))
        assertTrue("bounded length", line.length < 260)

        DetailTagsDiagnostics.record(snap(tab = "details", source = "net"))
        val latest = DetailTagsDiagnostics.line()!!
        assertTrue(latest.contains("tab=details"))
        assertTrue(latest.contains("source=net"))
        DetailTagsDiagnostics.reset()
        assertNull(DetailTagsDiagnostics.line())
    }

    @Test
    fun `diagnostics and ViewModel thread real source and completeness without names`() {
        val diagnostics = source("data/reporting/Diagnostics.kt")
        assertTrue(
            diagnostics.contains("DetailTagsDiagnostics.line()?.let { report.appendLine(it) }")
        )
        val vm = source("ui/detail/DetailViewModel.kt")
        assertTrue(vm.contains("onSource = { source -> tmdbAnswerSource = source }"))
        assertTrue(vm.contains("onCompleteness = { completeness ->"))
        assertTrue(vm.contains("recordDetailTagsDiagnostics()"))
        assertTrue(vm.contains("lastDetailCompleteness?.label ?: \"none\""))
        assertTrue(vm.contains("parked = tmdbReadParked()"))
        assertTrue(vm.contains("if (kids) {"))
        assertTrue(vm.contains("_tmdbDetail.value?.keywords?.list().orEmpty().distinctBy { it.id }.size"))
        assertTrue(vm.contains("genreSrc = _genreSource.value"))
        assertTrue(vm.contains("detailGenres = lastGenreDetailCount"))
        assertTrue(vm.contains("metaGenres = lastGenreMetaCount"))
        val recordBlock = vm
            .substringAfter("private fun recordDetailTagsDiagnostics() {")
            .substringBefore("private fun loadTvdbExtras(")
        assertFalse("record never formats a keyword name", recordBlock.contains(".name"))
        assertFalse(recordBlock.contains("keyword.name"))

        val tv = source("ui/detail/DetailScreen.kt")
        assertTrue(tv.contains("viewModel.noteDetailTab(activeTab.name.lowercase())"))
        val phone = source("ui/mobile/DetailScreenMobile.kt")
        assertTrue(phone.contains("viewModel.noteDetailTab(activeTab.name.lowercase())"))

        val snapshotSource = source("data/reporting/DetailTagsDiagnostics.kt")
        assertFalse(snapshotSource.contains("keywordName"))
        assertFalse(snapshotSource.contains(".name"))
    }

    private fun source(relative: String): String {
        val roots = listOf(
            "src/main/java/com/kennyb1201/kbstream/$relative",
            "app/src/main/java/com/kennyb1201/kbstream/$relative"
        )
        val file = roots.map { File(it) }.firstOrNull { it.isFile }
            ?: error("source missing: $relative")
        return file.readText()
    }
}
