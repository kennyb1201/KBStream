package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide entry's cache path, durable verdicts and grid landing, where pure
 * tests cannot reach them (spec 2026-12-10, F2, F3, F4, F6, F7).
 *
 * The rules are pinned in [com.kennyb1201.kbstream.data.iptv.GuideMatchKeyTest],
 * [com.kennyb1201.kbstream.data.iptv.GuideEntryTraceTest] and the first-paint
 * tests. What is left is the shape of the wiring: the head read asks the match
 * table only, the fill runs behind it, the entry's stages come from the head
 * request alone, the negative key is durable, a raced warm is not held, and
 * entry focus lands in the grid.
 */
class GuideEntryCachePathContractTest {

    private val repository: String by lazy { read("data/iptv/IptvRepository.kt") }

    private val viewModel: String by lazy { read("ui/iptv/IptvViewModel.kt") }

    private val grid: String by lazy { read("ui/iptv/GuideGridView.kt") }

    private val trace: String by lazy { read("data/iptv/GuideEntryTrace.kt") }

    @Test
    fun `the head read answers from the match table and builds no snapshot`() {
        assertTrue(
            "the mode exists and is off by default, so the picker and mobile keep the full read",
            repository.contains("cachedOnly: Boolean = false")
        )
        assertTrue(
            "the snapshot and the fuzzy pass are skipped together",
            repository.contains("val skipResolve = cachedOnly && unresolved.isNotEmpty()")
        )
        assertTrue(
            "a skipped stage is named deferred, not given a small number",
            repository.contains("\"snapshot=deferred\"") && repository.contains("\"resolve=deferred\"")
        )
        assertTrue(
            "and a partial answer is never memoized as the whole window",
            repository.contains("if (answers.isNotEmpty() && !skipResolve) {")
        )
        val snapshotBlock = repository.substringAfter("val skipResolve = cachedOnly && unresolved.isNotEmpty()")
            .substringBefore("val resolvedMatches = if (")
        assertTrue(
            "no snapshot build survives on the cache-only path",
            snapshotBlock.contains("val snapshots: List<GuideSnapshot> = if (unresolved.isEmpty() || skipResolve)")
        )
    }

    @Test
    fun `the collection fills the head behind first paint and then reads the tail`() {
        val request = viewModel.substringAfter("fun requestGuideGridWindow(")
            .substringBefore("private fun gridWindowKey(")
        assertTrue(
            "the head is the cached read",
            request.contains("readChunk(headIds, cachedOnly = true, chunkName = \"head\")")
        )
        assertTrue(
            "the fill is only what the table could not answer",
            request.contains("headIds.filterNot { it in answeredByCachedHead }")
        )
        assertTrue(
            "and the tail is last",
            request.indexOf("chunkName = \"fill\"") < request.indexOf("chunkName = \"tail\"")
        )
        assertTrue(
            "every read carries its chunk word, so the trace can tell them apart",
            request.contains("chunk = chunkName")
        )
    }

    @Test
    fun `only the head request writes the entry line`() {
        assertTrue(
            "the trace filters by entry request identity (head + its fill), not only chunk",
            trace.contains("entryRequestId == activeRequestId") &&
                trace.contains("chunk == CHUNK_HEAD")
        )
        assertTrue(
            "and the interactive line needs the rows and the focus",
            trace.contains("if (rowsPaintedAtMs <= 0L || focusLandedAtMs <= 0L) return")
        )
        assertTrue(
            "a missed interactive budget is named at 2 s",
            trace.contains("INTERACTIVE_ALERT_MS = 2_000L")
        )
    }

    @Test
    fun `the negative verdict is durable, and a raced warm is never held`() {
        assertTrue(
            "the key is built from the playlist and the guide's own import stamp",
            repository.contains("GuideMatchKey.negative(") &&
                repository.contains("GuideImportStamp.of(appContext, url)")
        )
        assertTrue(
            "and the stamp moves exactly when an import promotes rows",
            repository.contains("GuideImportStamp.record(appContext, normalizedUrl)")
        )
        assertFalse(
            "the per-process nonce is gone from the repository",
            repository.contains("NEGATIVE_MATCH_NONCE")
        )
        assertTrue(
            "a snapshot that crossed an import is not cached under the old revision",
            repository.contains("currentRevision == revision")
        )
    }

    @Test
    fun `entry focus lands in the grid, and viewer input cancels the grab`() {
        assertTrue(
            "F2 2026-12-12: the landing is the selected group's sidebar row, and a " +
                "hidden sidebar or an empty group list falls back to the channel column",
            grid.contains("groupKey != null -> \"sidebar\"") &&
                grid.contains("else -> \"channel\"") &&
                grid.contains("val sidebarTarget = if (!overlayMode && sidebarVisible)") &&
                grid.contains("channelRequesters[firstRow.channelKey]")
        )
        assertTrue(
            "a press before the grab lands owns focus",
            grid.contains("pressOwnsLanding") &&
                grid.contains("pressOwnsLanding -> \"viewerPress\"")
        )
        assertTrue(
            "the landing closes the interactive leg (Batch F overlay lands channel-side, not a cell)",
            grid.contains("GuideEntryTrace.markFocusLanded(") &&
                !grid.contains("overlayCellId") &&
                grid.contains("groupKey != null -> \"sidebar\"") &&
                grid.contains("else -> \"channel\"")
        )
        assertTrue(
            "and the line still says whether the sidebar was showing",
            grid.contains("\"sidebar=\$sidebarVisible overlay=\$overlayMode\"")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
