package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Up reaches the guide's header buttons, and a press that cannot land is retried
 * (2026-12-06).
 *
 * The field report was "hard to get focus up to the top buttons ... it fights
 * me". Two shapes caused it and neither is visible without a remote:
 *
 *  - the chips row handled DOWN only, so Up out of it was left to the default
 *    spatial search, which from the left end of the row may find no candidate
 *    above it and leave the press dead;
 *  - the grid asked for the header with a ONE-SHOT `requestFocus()` and consumed
 *    the press whatever it returned. When the header's node was not attached yet
 *    (entry settling, a row swap, a toggle press) the ask failed, the claim had
 *    already been made, and focus did not move.
 *
 * What this pins is the shape that fixes both: Up is an explicit ask, the ask is
 * retried across frames, and the grid's reclaim still learns whether the gain it
 * sees was the one it asked for.
 */
class GuideHeaderFocusContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private companion object {
        const val GUIDE = "com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt"
        const val GRID = "com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt"
    }

    @Test
    fun `up out of the chips row asks the header instead of hoping`() {
        val guide = source(GUIDE)
        assertEquals(
            "the chips row must answer Up itself - the default search may find " +
                "nothing above the left end of the row",
            Regex("^\\s+askHeaderFocus\\(\\)$", RegexOption.MULTILINE)
                .findAll(guide)
                .count(),
            1
        )
        assertTrue(
            "and the ask must name the header's own node",
            guide.contains("runCatching { viewToggleFocusRequester.requestFocus() }")
        )
        assertTrue(
            "retried across frames, like every other handoff on this screen",
            guide.contains("LaunchedEffect(headerFocusAsks)")
        )
    }

    @Test
    fun `the grid's up-to-header is an ask that retries`() {
        val grid = source(GRID)
        assertEquals(
            "each Up exit must go through the one ask (the three grid exits plus " +
                "the preview's Up/fallback paths)",
            Regex("^\\s+askHeaderFocus\\(\\)$", RegexOption.MULTILINE)
                .findAll(grid)
                .count(),
            4
        )
        assertTrue(
            "the ask must be synchronous first - a press that works should not " +
                "cost a frame",
            grid.contains("if (runCatching { headerFocusRequester.requestFocus() }") &&
                grid.contains(".getOrDefault(false)) return")
        )
        assertTrue(
            "and a miss must be retried across frames",
            grid.contains("while (!landed && attempts < PENDING_FOCUS_ATTEMPTS)")
        )
        assertTrue(
            "a retry that never lands must clear the handoff, so the next loss " +
                "is reclaimed instead of swallowed",
            grid.contains("if (!landed) headerHandoff = false")
        )
    }

    @Test
    fun `the one-shot ask is gone`() {
        // The exact shape that caused the dead press: a single request whose
        // result WAS the handoff flag.
        assertFalse(
            "no site may arm the handoff from a one-shot request again",
            source(GRID).contains(
                "headerHandoff =\n                        runCatching { headerFocusRequester.requestFocus() }"
            )
        )
    }

    @Test
    fun `a gain the grid did not ask for is still reclaimed`() {
        val grid = source(GRID)
        assertTrue(
            "the reclaim must survive: it is what keeps a stray focus pass from " +
                "stealing the grid mid-scroll",
            grid.contains("grid focus-reclaim signal=\$headerGainSignal")
        )
        assertTrue(
            "and it must stand down for the gain it did ask for",
            grid.contains("guide header gain asked signal=\$headerGainSignal") ||
                grid.contains("if (headerHandoff) {")
        )
    }
}
