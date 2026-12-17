package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2026-12-12 guide changes, pinned from the sources.
 *
 * F1: Kenny does not want the half-hour ticks in the TOP time ruler - the ticks
 * inside the programme cells stay ("You can leave them in the guide, I just don't
 * like the very top ones"). The header used to draw a 2dp mark at every ruler
 * mark's left edge; the alternating shade alone now carries the column lock.
 *
 * F3: Right out of the channel list opened the grid on 12 PM at 14:04. The window
 * is opened once and [hourRolloverWindow] only rolls a window exactly one hour
 * behind, so an axis the clock left two hours ago stayed where it was. Entry and
 * the sidebar->grid Right now refresh it, and neither move re-creates the window
 * on every press.
 *
 * Source-reading style, like the guide's other contract tests: this module has no
 * Compose test harness.
 */
class GuideRulerAndAxisContractTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")

    /** The sticky header's own ruler marks. */
    private val ruler = grid.slice(
        "hourMarks(window, rememberUse24HourClock()).forEach { mark ->",
        "// Header-clip F1a:"
    )

    /** The in-cell half-hour ticks, which stay. */
    private val cellTicks = grid.slice(
        "val boundaryTicks = remember(",
        "boundaryTicks.forEach { tick ->"
    )

    /** The axis refresh and both of its callers. */
    private val refresh = grid.slice(
        "fun refreshAxisOnEntry(why: String, landed: String)",
        "// ENTRY-FOCUS F1b/F1c:"
    )

    private val enterGrid = grid.slice(
        "fun enterGrid(rowIndex: Int)",
        "fun activateCell(item: IptvChannelWithEpg, cell: GridCell)"
    )

    private val grab = grid.slice(
        "LaunchedEffect(entryFocusArmed, rows)",
        // Collapsed text, so the marker is the line's own text, not its indent.
        "F1a/F1b: delivers one in-grid move"
    )

    // ── F1: the header has no ticks, the cells keep theirs ───────────────────

    @Test
    fun `the top time ruler draws no ticks`() {
        assertFalse(
            "F1: the 2dp mark at the ruler's left edge is gone",
            ruler.contains(".width(2.dp)")
        )
        assertFalse(
            "F1: and its half-hour alpha with it",
            ruler.contains("mark.isHalfHour")
        )
        assertTrue(
            "F1: the mark itself, its label and its width are unchanged",
            ruler.contains("contentAlignment = Alignment.BottomStart") &&
                ruler.contains("(GRID_RULER_MARK_MINUTES * GRID_SCALE_DP_PER_MIN).dp") &&
                grid.contains("val line = hourMarkLine(mark)")
        )
        assertTrue(
            "F1: the alternating shade is what still locks the ruler to the columns",
            ruler.contains(".background( if (halfHourStripeEven(") &&
                ruler.contains("KBSurface") && ruler.contains("KBSurfaceRaised")
        )
    }

    @Test
    fun `the half-hour ticks inside the cells stay`() {
        assertTrue(
            "F1: Kenny keeps the ticks in the guide body",
            cellTicks.isNotEmpty() && grid.contains("boundaryTicks.forEach { tick ->")
        )
    }

    // ── F3: the axis is current at entry and on the sidebar->grid Right ─────

    @Test
    fun `entry and the sidebar collapse refresh the axis to now`() {
        assertTrue(
            "F3: guide entry calls the refresh before it lands focus",
            grab.contains("refreshAxisOnEntry(if (overlayMode) \"overlay-entry\" else \"guide-entry\", \"live\")")
        )
        assertTrue(
            "F1: entry is a new session, so a page from an earlier visit is cleared " +
                "before the refresh",
            grab.indexOf("pagedByViewer = false") in 0 until
                grab.indexOf("refreshAxisOnEntry(if (overlayMode) \"overlay-entry\" else \"guide-entry\", \"live\")")
        )
        assertTrue(
            "F3: the sidebar -> grid collapse calls it too",
            enterGrid.contains("refreshAxisOnEntry(\"sidebar-right\", \"channel\")")
        )
        assertTrue(
            "F1: sidebar-Right is a new session too",
            enterGrid.indexOf("pagedByViewer = false") in 0 until
                enterGrid.indexOf("refreshAxisOnEntry(\"sidebar-right\", \"channel\")")
        )
    }

    @Test
    fun `the refresh reopens a stale window at the live hour and keeps a paged one`() {
        assertTrue(
            "F3: a viewer who paged keeps their window",
            refresh.contains("if (pagedByViewer)")
        )
        assertTrue(
            "F3/F1: the window anchors to the hour that is live now, even when a " +
                "previous session paged it forward",
            refresh.contains("val opening = GridWindow.opening(now)") &&
                refresh.contains("if (opening != window)")
        )
        assertTrue(
            "F3: the left edge goes back to the live hour, so the first cell is live",
            refresh.contains("timeScroll.scrollTo(0)")
        )
        assertTrue(
            "F1: a stale landing is dropped and the previous axis scroll cancelled " +
                "before the new scroll-to-0 runs",
            refresh.contains("pendingFocus = null") &&
                refresh.contains("axisScrollJob?.cancel()") &&
                refresh.indexOf("axisScrollJob?.cancel()") in 0 until
                refresh.indexOf("timeScroll.scrollTo(0)")
        )
        assertTrue(
            "F1: a landing scroll aimed at a cell outside the new window is ignored",
            grid.contains("cell.endUtcMillis <= window.startUtcMillis") &&
                grid.contains("cell.startUtcMillis >= window.endUtcMillis")
        )
    }

    @Test
    fun `one trace line names the window, the scroll and the focused cell`() {
        assertTrue(
            "F3: a recurrence must be readable from one paste",
            refresh.contains("\"grid axis why=\$why now=\$now window=\${window.startUtcMillis} \"") &&
                refresh.contains("\"scroll=\${timeScroll.value} cell=\${focusedCellId}\"")
        )
        assertTrue(
            "F3: and a kept (paged) axis says so",
            refresh.contains("grid axis kept why=\$why paged=true window=\${window.startUtcMillis}")
        )
        assertTrue(
            "F1: the diagnostics line names why, now, window, paged, scroll and landed",
            refresh.contains("\"guide.axis why=\$why now=\$nowLabel \"") &&
                refresh.contains("\"paged=\$pagedByViewer scroll=\${timeScroll.value} landed=\$landed\"")
        )
        assertTrue(
            "F1: the phone grid gets the same entry re-anchor",
            source("com/kennyb1201/kbstream/ui/mobile/GuideGridMobileView.kt")
                .contains("guide.axis why=entry now=") &&
                source("com/kennyb1201/kbstream/ui/mobile/GuideGridMobileView.kt")
                    .contains("window = GridWindow.opening(now)")
        )
    }

    // ── Source helpers ────────────────────────────────────────────────────

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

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
        throw AssertionError("could not find src/main/java from ${System.getProperty("user.dir")}")
    }
}
