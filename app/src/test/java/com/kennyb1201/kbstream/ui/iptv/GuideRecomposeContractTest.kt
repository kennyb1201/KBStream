package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F5: the guide grid recomposes only the old/new rows and cells on a D-pad step. */
class GuideRecomposeContractTest {

    private val grid by lazy { source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt") }

    private val itemsLambda by lazy {
        val start = grid.indexOf("itemsIndexed(items = rows, key = { _, row -> row.channelKey })")
        assertTrue("the lazy column's items lambda is missing", start >= 0)
        val end = grid.indexOf("private fun ProgramRow(", start)
        grid.substring(start, end)
    }

    private val programCell by lazy {
        val start = grid.indexOf("internal fun ProgramCell(")
        assertTrue("ProgramCell is missing", start >= 0)
        val end = grid.indexOf("private fun GridTopBand(", start)
        grid.substring(start, end)
    }

    @Test
    fun `the items lambda derives row focus instead of reading focusedRow directly`() {
        assertTrue(
            "row focus is a derived boolean",
            itemsLambda.contains("derivedStateOf { focusedRow == index }")
        )
        assertFalse(
            "the item lambda must not compare focusedRow directly",
            itemsLambda.contains("isFocusedRow = index == focusedRow")
        )
        assertFalse(
            "the item lambda must not read focusedCellId directly",
            itemsLambda.contains("focusedCellId = if (index == focusedRow) focusedCellId else null")
        )
        assertTrue(
            "focusedCellId is provided lazily to the focused row only",
            itemsLambda.contains("focusedCellIdProvider = focusedCellIdProvider") &&
                itemsLambda.contains("if (rowFocusedState.value) focusedCellIdState.value else null")
        )
        assertTrue(
            "root callbacks are remembered and take index/key parameters",
            itemsLambda.contains("stableOnChannelKey") &&
                itemsLambda.contains("stableOnCellFocus") &&
                itemsLambda.contains("stableOnCellKey")
        )
    }

    @Test
    fun `rows and program cells have stable model and per-cell derived focus`() {
        assertTrue(grid.contains("@Immutable\nprivate class GridRowModel("))
        assertTrue(
            "per-cell focus is derived so only old/new cells flip",
            grid.contains("val cellFocused by remember(cell.id)") &&
                grid.contains("derivedStateOf { cell.id == currentFocusedCellId.value }")
        )
        assertFalse(
            "ProgramCell must not take nowMs",
            programCell.contains("nowMs: Long")
        )
        assertTrue(
            "the live fill derives its fraction from the clock state instead of nowMs",
            programCell.contains("val fillFraction by remember(cell.id)") &&
                programCell.contains("targetValue = fillFraction")
        )
        assertTrue(
            "the animated gradient is drawn in drawBehind, not read in composition",
            programCell.contains(".drawBehind {") &&
                programCell.contains("animatedFill to KBAccent.copy(alpha = 0.30f)") &&
                !programCell.contains("Modifier.background(\n                        Brush.horizontalGradient(")
        )
        assertFalse(
            "the old composition-read gradient background is gone",
            programCell.contains("animatedFill to Color.Transparent,") &&
                programCell.contains("Modifier.background(") &&
                programCell.indexOf("animatedFill") > programCell.indexOf(".drawBehind {")
        )
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
