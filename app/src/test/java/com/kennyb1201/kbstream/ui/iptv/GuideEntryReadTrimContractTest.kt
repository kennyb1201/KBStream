package com.kennyb1201.kbstream.ui.iptv

import com.kennyb1201.kbstream.data.iptv.EpgWindow
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (guide instant-load spec 2026-12-19): the entry read is trimmed.
 *
 * The grid asks only its matched source for each channel, reads the lite
 * program columns (description/category are not on the entry path), sizes the
 * per-channel cap to the drawn span plus the past margin, runs per-source
 * match-table and alias loads in parallel, and defers the tail beyond the
 * first viewport behind first paint. Source-reading pins, same style as the
 * guide's other contract tests.
 */
class GuideEntryReadTrimContractTest {

    private companion object {
        const val REPOSITORY = "com/kennyb1201/kbstream/data/iptv/IptvRepository.kt"
        const val VIEWMODEL = "com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt"
    }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source not found: $path")
    }

    @Test
    fun `the per-channel cap is the drawn span plus the past margin`() {
        val hour = GuideGrid.HOUR_MS
        assertEquals(
            "the past margin mirrors EpgWindow's past half",
            (EpgWindow.READ_PAST_MS / hour).toInt(),
            GuideGrid.PAST_MARGIN_HOURS
        )
        assertEquals(6, GuideGrid.READ_WINDOW_HOURS - GuideGrid.PAST_MARGIN_HOURS)
        assertEquals(
            "the cap covers the read window it claims",
            GuideGrid.READ_WINDOW_HOURS * GuideGrid.PROGRAMS_PER_HOUR,
            GuideGrid.PER_CHANNEL_LIMIT
        )
        assertTrue(
            "trimmed from the old ten-hour cap",
            GuideGrid.PER_CHANNEL_LIMIT < 10 * GuideGrid.PROGRAMS_PER_HOUR
        )
    }

    @Test
    fun `the grid entry read uses the lite program query`() {
        val repo = source(REPOSITORY)
        val gridRead = repo
            .substringAfter("suspend fun loadGuideGridWindow(")
            .substringBefore("private fun warmMissReason(")
        assertTrue(
            "the entry grid query omits description and category",
            gridRead.contains("getProgramsForChannelsInWindowLite(")
        )
        assertTrue(
            "the full query with description/category is not on the entry read",
            !gridRead.contains("dao.getProgramsForChannelsInWindow(\n")
        )
    }

    @Test
    fun `program keys are grouped by matched source and queried in parallel`() {
        val repo = source(REPOSITORY)
        val gridRead = repo
            .substringAfter("suspend fun loadGuideGridWindow(")
            .substringBefore("private fun warmMissReason(")
        assertTrue(
            "each channel keeps the source it matched",
            gridRead.contains("sourceUrlByPlaylistId") &&
                gridRead.contains("canonicalGuideUrl(")
        )
        assertTrue(
            "program keys are grouped by that source instead of all sources fan-out",
            gridRead.contains("val keysBySource = LinkedHashMap<String, MutableList<String>>()") &&
                gridRead.contains("keysBySource.getOrPut(sourceUrl) { ArrayList() }.add(programKey)")
        )
        assertTrue(
            "grouped keys are queried asynchronously",
            gridRead.contains("keysBySource.flatMap { (sourceUrl, programKeys) ->") &&
                gridRead.contains("async(Dispatchers.IO) {")
        )
        assertTrue(
            "per-source match-table loads run in parallel, merged in source order",
            gridRead.contains("loadCachedMatchesAcrossSources(") &&
                repo.contains("private suspend fun loadCachedMatchesAcrossSources(") &&
                repo.substringAfter("private suspend fun loadCachedMatchesAcrossSources(")
                    .substringBefore("private fun canonicalGuideUrl(")
                    .contains("async(Dispatchers.IO) {")
        )
        assertTrue(
            "alias lookups for entry fill run per source in parallel too",
            repo.substringAfter("private suspend fun resolveMatchesViaAliasIndex(")
                .contains("probeKeys.chunked(ALIAS_QUERY_BATCH_SIZE)")
        )
    }

    @Test
    fun `the tail waits for first paint and never blanks painted rows`() {
        val vm = source(VIEWMODEL)
        assertTrue(
            "the tail is deferred behind a short pause after the head fill",
            vm.contains("const val GUIDE_TAIL_PAINT_DEFER_MS = 120L") &&
                vm.contains("delay(GUIDE_TAIL_PAINT_DEFER_MS)") &&
                vm.contains("readChunk(restIds, cachedOnly = false, chunkName = \"tail\")")
        )
        assertTrue(
            "the deferred tail still runs only after the head chunk was published",
            vm.indexOf("readChunk(fillIds, cachedOnly = false, chunkName = \"fill\")") <
                vm.indexOf("delay(GUIDE_TAIL_PAINT_DEFER_MS)")
        )
    }
}
