package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A guide landing must outlive the guide's own data arriving.
 *
 * Field 2026-12-07 (TCL Smart TV, 0.9.692 `0577e7c`): "guide scrolling is still
 * messed up". The paste is shaped differently from the previous one and names
 * the bug: six `grid handoff channel-right` lines for the SAME row and the same
 * target cell, every one `requester=false direct=false fallback=true`, and not
 * one `grid handoff pending-giveup` among them. Six presses were consumed, six
 * fallbacks were posted, and the landing reported nothing at all - so it never
 * ran to its own end.
 *
 * `rows` is `remember(items, programsVersion, window)`, i.e. rebuilt by every
 * guide answer, and the landing effect was keyed on it. Any answer landing while
 * a handoff was in flight restarted the effect, which then read the
 * `pendingFocus = null` the previous run had written and returned on its first
 * line. Pressing RIGHT from the channel column is exactly the move that needs
 * that effect: its target is the row's first programme, which has no requester
 * until the time axis has brought it into composition. So the press that most
 * needs a landing is the one whose landing is most likely to be aborted - and on
 * a guide still filling in, that is every press.
 *
 * The effect is keyed on [pendingFocus] alone now and reads the live rows through
 * `rememberUpdatedState`. These read the source because the grid is Compose and
 * this module has no harness for it; the give-up line is pinned with it, because
 * an abort that leaves no line is the whole reason this took a field paste to
 * find.
 */
class GuideLandingSurvivesRowsRebuildTest {

    private companion object {
        const val GRID_VIEW = "com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt"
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val grid = source(GRID_VIEW)

    @Test
    fun `the landing is not restarted by the guide's own data`() {
        assertTrue(
            "the landing reads the LIVE rows rather than the ones it started with",
            grid.contains("val liveRows by rememberUpdatedState(rows)")
        )
        assertTrue(
            "and is keyed on the target alone",
            grid.contains("LaunchedEffect(pendingFocus) {")
        )
        assertFalse(
            "a key that includes `rows` restarts the landing on every page answer, " +
                "and the restart reads the null the previous run wrote: the " +
                "0.9.692 paste's six dead right presses",
            grid.contains("LaunchedEffect(pendingFocus, rows, window)")
        )
        assertTrue(
            "the row it lands on is resolved from those live rows",
            grid.contains("if (target.rowIndex !in liveRows.indices) return@LaunchedEffect") &&
                grid.contains("val row = liveRows[target.rowIndex]")
        )
    }

    @Test
    fun `a page landing follows the page it was asked for`() {
        assertTrue(
            "FIRST/LAST are answered against the rows the page produces, asked " +
                "again on every attempt - a cell frozen from the old window is " +
                "the landing that used to ask a requester that no longer exists",
            grid.contains("fun liveLandingCell(): GridCell? =") &&
                grid.contains("liveRows.getOrNull(target.rowIndex)?.cells?.firstOrNull { !it.isGap }") &&
                grid.contains("liveRows.getOrNull(target.rowIndex)?.cells?.lastOrNull { !it.isGap }")
        )
        assertTrue(
            "and the retry asks that cell, not the one captured before the scroll",
            grid.contains("val askCell = liveLandingCell() ?: cell") &&
                grid.contains("askCell != null -> cellRequesters[askCell.id]")
        )
    }

    @Test
    fun `a landing that cannot land still says so`() {
        assertTrue(
            "the give-up line survives: a handoff that dies without a line is what " +
                "made six consumed presses look like six presses that did nothing",
            grid.contains("grid handoff pending-giveup row=")
        )
    }
}
