package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scrolling the guide, after the 2026-12-08 field report: "scrolling through the
 * guide is all messed up" (TCL, 0.9.700 paste).
 *
 * The paste's numbers say what the report could not: ordinary `cell-right`
 * handoffs that reported `direct=true` were each followed by a
 * `grid focus-reclaim` - the header taking focus the grid never asked it to
 * take - plus a memory-critical trim and decodes over 33 ms in 4,774 of 5,036
 * frames. So the guide was not merely slow; its focus was being taken and handed
 * back after successful presses, once per press.
 *
 * What this file pins:
 *
 *  - **F2, the settle window.** A press owns focus for a moment after it lands,
 *    because the reveal scroll re-composes the row and the platform re-seats
 *    focus by picking the header. During that window a header gain is answered
 *    with one request for the press's own cell - not with the reclaim, which
 *    scrolls. And the direct handoff now keeps its target ANCHORED in the row
 *    slice while the reveal runs, which is what stops the focused node being
 *    composed away in the first place.
 *  - **F2, the reclaim's reason.** Every reclaim line names the evidence it has:
 *    revocation (the cell is still there), disposal (it is gone from the rebuilt
 *    window) or unknown (nothing was remembered) - so `unknown` after a press is
 *    a reportable bug rather than noise.
 *  - **F3, page landings.** A paged press lands on the programme at the new
 *    page's own edge, not on the row's first programme in the window.
 *  - **F4, the LEFT walk.** A step inside a row is a cell move; only the row's
 *    first cell (with no earlier page to reach) hands off to the channel column.
 *  - **F5, the frame meter.** The TV grid reports `guide` scroll and walk frames
 *    to COPY DIAGNOSTICS, which it never did - the paste this file is about had
 *    no guide frame line at all.
 */
class GuideScrollSettleTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")

    // ── F3: the page landing, as a rule ───────────────────────────────────

    @Test
    fun `a page lands on the programme at the new edge`() {
        val cells = listOf(
            cell("a", 0, 1_800_000),
            cell("b", 1_800_000, 3_600_000),
            cell("c", 3_600_000, 5_400_000)
        )
        assertEquals(
            "the programme covering the edge is the continuation",
            cells[1],
            cellAtEdge(cells, 2_000_000)
        )
        assertEquals(
            "an edge exactly on a boundary is the programme that starts there",
            cells[2],
            cellAtEdge(cells, 3_600_000)
        )
    }

    @Test
    fun `a page edge with a gap in the row still lands inside the row`() {
        val cells = listOf(
            cell("a", 0, 1_800_000),
            gap("g", 1_800_000, 3_600_000),
            cell("c", 3_600_000, 5_400_000)
        )
        assertEquals(
            "a gap at the edge is not a landing: the next programme is",
            cells[2],
            cellAtEdge(cells, 2_000_000)
        )
        assertEquals(
            "and past the row's last programme the last one is the only honest landing",
            cells[2],
            cellAtEdge(cells, 9_000_000)
        )
        assertNull("a row with no programmes has nothing to land on", cellAtEdge(emptyList(), 0))
    }

    @Test
    fun `the right page asks for the edge, not the first cell`() {
        val page = grid.slice("val next = window.paged(", "Key.DirectionUp, Key.DirectionDown")
        assertTrue(
            "the landing is resolved at the new window's own start",
            page.contains("edgeUtcMillis = next.startUtcMillis")
        )
        assertFalse(
            "and not by the row's first programme, which is a different time",
            page.contains("landing = GridLanding.FIRST")
        )
        assertTrue("the trace names the edge", page.contains("landing=edge"))
    }

    @Test
    fun `the landing effect resolves the edge against the rows it gets`() {
        val landing = grid.slice("LaunchedEffect(pendingFocus)", "// F1b: the sidebar")
        assertTrue(
            "a paged landing resolves its cell by time",
            landing.contains("edge != null -> cellAtEdge(row.cells, edge)")
        )
        assertTrue(
            "and the retry re-asks the same way, not with a stale cell",
            landing.contains("?.cells?.let { cellAtEdge(it, edge) }")
        )
        assertTrue(
            "a landed press says which cell took it",
            landing.contains("\"grid landing row=${'$'}{target.rowIndex} cell=${'$'}{askCell?.id} \"")
        )
    }

    // ── F2: the settle window ─────────────────────────────────────────────

    @Test
    fun `a press owns focus for its settle window`() {
        val effect = grid.slice("LaunchedEffect(headerGainSignal)", "LaunchedEffect(headerFocusAsks)")
        val regainAt = effect.indexOf("if (pressOwnsLanding) {")
        assertTrue("the reclaim knows about the press's window", regainAt > 0)
        assertTrue(
            "the window is answered before any reclaim is posted",
            regainAt < effect.indexOf("grid focus-reclaim signal=")
        )
        assertTrue(
            "and before the scroll a reclaim would do",
            regainAt < effect.indexOf("pendingSidebarFocus = true")
        )
        assertTrue(
            "the regain asks for the press's own cell, then returns",
            effect.substringAfter("if (pressOwnsLanding) {").substringBefore("if (sidebarVisible")
                .let { it.contains("cellRequesters[it.id]") && it.contains("if (direct) return@LaunchedEffect") }
        )
        assertTrue(
            "the line is a regain, not a reclaim",
            effect.contains("grid focus-regain signal=")
        )
    }

    @Test
    fun `every press arms the window, and a direct handoff anchors its cell`() {
        val handoff = grid.slice("fun handoffFocus(", "fallback=${'$'}{!direct}")
        assertTrue("the press arms the window", handoff.contains("ownLandingForPress()"))
        assertTrue(
            "and the direct path keeps the target in the row's composed slice while " +
                "the reveal scrolls, so the focused node is not disposed under it",
            handoff.contains("pendingScrollCellId = landing.id") &&
                handoff.contains("scrollTimeTo(row, landing, animate = !reducedMotion)") &&
                handoff.contains("if (pendingScrollCellId == landing.id) {") &&
                handoff.contains("pendingScrollCellId = null")
        )
        assertTrue(
            "paging right is a press too",
            grid.slice("val next = window.paged(", "Key.DirectionUp, Key.DirectionDown")
                .contains("ownLandingForPress()")
        )
        assertTrue(
            "and entering the grid from the sidebar",
            grid.slice("fun enterGrid(", "val row = rows.getOrNull(rowIndex) ?: return")
                .contains("ownLandingForPress()")
        )
        assertTrue(
            "the window is a wall-clock brief, not a frame count",
            grid.contains("private const val PRESS_OWN_MS = 320L") &&
                grid.contains("delay(PRESS_OWN_MS)")
        )
    }

    @Test
    fun `every reclaim says what the evidence was`() {
        val effect = grid.slice("LaunchedEffect(headerGainSignal)", "LaunchedEffect(headerFocusAsks)")
        assertTrue(
            "the classification exists",
            effect.contains("val reclaimReason = when {") &&
                effect.contains("cell != null -> \"revocation\"") &&
                effect.contains("focusedCellId != null -> \"disposal\"") &&
                effect.contains("else -> \"unknown\"")
        )
        assertEquals(
            "and every reclaim line carries it",
            3,
            Regex("reason=\\\$reclaimReason").findAll(effect).count()
        )
        assertTrue(
            "the sidebar reclaim is the asked-for one, and says so",
            effect.contains("home=sidebar \" +\n                \"reason=asked")
        )
    }

    // ── F4: the LEFT walk ─────────────────────────────────────────────────

    @Test
    fun `LEFT inside a row is a cell move`() {
        val cells = listOf(
            cell("a", 0, 1_800_000),
            cell("b", 1_800_000, 3_600_000),
            cell("c", 3_600_000, 5_400_000)
        )
        assertSame(
            "mid-row LEFT moves one programme left",
            cells[1],
            horizontalTarget(cells, "c", -1)
        )
        assertSame(
            "and the row's first cell has no earlier cell to move to",
            null,
            horizontalTarget(cells, "a", -1)
        )
    }

    @Test
    fun `only a first cell hands LEFT to the channel column`() {
        val left = grid.slice("Key.DirectionLeft -> {", "Key.DirectionRight -> {")
        assertTrue("a cell target is a move", left.contains("handoffFocus(rowIndex, target, \"cell-left\")"))
        assertTrue(
            "the column is reached only when no cell is left, and the window cannot page back",
            left.indexOf("handoffFocus(rowIndex, null, \"cell-left-to-channel\")") >
                left.indexOf("horizontalTarget(row.cells, cell.id, -1)")
        )
    }

    // ── F5: the guide frame meter ─────────────────────────────────────────

    @Test
    fun `the guide reports its own frames`() {
        assertTrue(
            "the row fling is measured as a guide scroll",
            grid.contains("TrackScrollFrames(label = \"guide\", state = rowListState)")
        )
        assertTrue(
            "and the D-pad walk as a guide walk, keyed on the cell the D-pad lands on",
            grid.contains("TrackFocusSteps(label = \"guide\", step = { focusedCellId ?: focusedRow })")
        )
    }

    // ── F1: entry on an 18k-channel lineup ────────────────────────────────

    @Test
    fun `entry builds cells for the rows that compose, not the whole lineup`() {
        val model = grid.slice("private class GridRowModel(", "private data class GridPendingFocus(")
        assertTrue(
            "the cells are built on demand, once per row",
            model.contains("private val cellsLazy = lazy {") &&
                model.contains("val cells: List<GridCell> get() = cellsLazy.value")
        )
        assertTrue(
            "and asking whether a row built never forces it (the requester prune)",
            model.contains("val cellsBuilt: Boolean get() = cellsLazy.isInitialized()")
        )
        val trace = source("com/kennyb1201/kbstream/data/iptv/GuideEntryTrace.kt")
        assertTrue(
            "entry reports the stage it owns, so a paste prices the remainder",
            trace.contains("fun markGridElapsed()") &&
                trace.contains("fun markComposeElapsed()") &&
                trace.contains("fun markRequestElapsed()")
        )
    }

    private fun cell(id: String, startMs: Long, endMs: Long) = GridCell(
        id = id,
        channelKey = "ch",
        startUtcMillis = startMs,
        endUtcMillis = endMs,
        title = id
    )

    /** A gap cell: no title is what makes it one. */
    private fun gap(id: String, startMs: Long, endMs: Long) = GridCell(
        id = id,
        channelKey = "ch",
        startUtcMillis = startMs,
        endUtcMillis = endMs,
        title = null
    )

    private fun source(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(from: String, to: String): String =
        substringAfter(from).substringBefore(to)

    private fun sourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("could not find src/main/java")
    }
}
