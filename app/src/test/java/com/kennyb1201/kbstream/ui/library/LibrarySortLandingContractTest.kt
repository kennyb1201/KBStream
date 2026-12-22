package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A new sort field lands on the first poster (2026-12-06).
 *
 * NuvioTVSmart 1.5.4 ships the same rule: choosing a sort order focuses the
 * first poster, the way Android TV does. Picking a field is a choice about the
 * content, so the top of the new order is what the viewer asked to see; leaving
 * focus on the chip made them press Down to find out what changed.
 *
 * A direction flip is not a landing: the chip is a two-state control (press
 * sorts, press again flips), so moving focus after every press would put the
 * flip behind a walk back to the chip. The effect is keyed on the field only.
 */
class LibrarySortLandingContractTest {

    private val screen by lazy { File(findMainSourceRoot(), SCREEN).readText() }

    private val grid by lazy {
        screen.substringAfter("private fun ItemGrid(")
            .substringBefore("private fun ListsPane(")
    }

    private val landing by lazy {
        File(
            findMainSourceRoot(),
            "com/kennyb1201/kbstream/ui/library/LibraryFocusLanding.kt"
        ).readText()
    }

    @Test
    fun `the grid knows the sort field it is showing`() {
        assertTrue(
            "the field is a parameter, so the effect can key on it",
            grid.contains("sortField: LibrarySort? = null,")
        )
        assertTrue(
            "and every full-width title grid hands it the screen's sort",
            screen.split("sortField = state.sort,").size - 1 == 3
        )
        assertTrue(
            "the personal-lists pane is not one of them: its grid owns the rail's " +
                "focus and has no such parameter - passing it there failed 0.9.678",
            !screen.substringAfter("onCreateList = { source, name ->")
                .substringBefore("// Long-press menu overlay")
                .contains("sortField =")
        )
    }

    @Test
    fun `a field change scrolls to the top and asks for the first poster`() {
        assertTrue(
            "the effect is keyed on the field alone, so a direction flip does not restart it",
            grid.contains("LaunchedEffect(sortField)") &&
                grid.contains("if (field == lastSortField) return@LaunchedEffect")
        )
        assertTrue(
            "the new order starts at the top",
            grid.contains("gridState.scrollToItem(0)")
        )
        assertTrue(
            "and the new first cell is landed through the shared observed helper",
            grid.contains("landLibraryGrid(") &&
                grid.contains("LibraryGridPolicy.FixedIndex(0)")
        )
        assertTrue(
            "the shared helper re-resolves and retries rather than reading one ask as a landing",
            landing.contains("while (attempts < BROWSE_RETURN_FOCUS_STEPS)") &&
                landing.contains("streak >= 2")
        )
    }

    @Test
    fun `an empty grid has nothing to land on`() {
        assertTrue(
            "no rows, no focus move - an empty list must not steal the D-pad",
            grid.contains("if (items.isEmpty()) return@LaunchedEffect")
        )
    }

    @Test
    fun `the direction flip is untouched`() {
        assertFalse(
            "no second effect on the direction",
            grid.contains("LaunchedEffect(sortField, sortAscending)")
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
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val SCREEN = "com/kennyb1201/kbstream/ui/library/LibraryScreen.kt"
    }
}
