package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (2026-12-18): the TV Library's three segmented rows are an explicit
 * focus chain that matches what the page paints.
 *
 * Field report: Down from the type row reversed to the filter row. The strip
 * split left three stacked lazy rows with no per-row focus groups or requesters,
 * so vertical movement was geometric search across three lazy groups plus the
 * grid, and a failed sort-group entry fell back to the root restorer's first
 * focusable - the filter row. These pins keep the hoisted states, per-row
 * requester/group/restorer, the filter/type/sort order (and CALENDAR variant),
 * and the entry-landing cancel in place.
 */
class LibraryStripFocusChainContractTest {

    private val source: String by lazy {
        val file = File(findSourceRoot(), "com/kennyb1201/kbstream/ui/library/LibraryScreen.kt")
        assertTrue("LibraryScreen.kt missing: $file", file.isFile)
        file.readText()
    }

    @Test
    fun `C1 row states are hoisted beside each other`() {
        assertTrue(source.contains("val stripState = rememberLazyListState()"))
        assertTrue(source.contains("val typeState = rememberLazyListState()"))
        assertTrue(source.contains("val sortState = rememberLazyListState()"))
        assertFalse(
            "row list states must not be created inline after the conditional type row",
            source.contains("state = rememberLazyListState()")
        )
        assertTrue(source.contains("state = stripState"))
        assertTrue(source.contains("state = typeState"))
        assertTrue(source.contains("state = sortState"))
    }

    @Test
    fun `C2 each row owns a requester and is a focus group with its own restorer`() {
        listOf("filterRowRequester", "typeRowRequester", "sortRowRequester").forEach { name ->
            assertTrue("$name must exist", source.contains("val $name = remember { FocusRequester() }"))
            assertTrue(
                "$name must sit on its RailRow before focusGroup + focusRestorer",
                Regex(
                    "\\.focusRequester\($name\\)\\s*\\.focusGroup\\(\\)\\s*\\.focusRestorer\\(\\)"
                ).containsMatchIn(source)
            )
        }
    }

    @Test
    fun `C3 down and up wiring matches painted order including CALENDAR`() {
        val filterAt = source.indexOf(".focusRequester(filterRowRequester)")
        val typeAt = source.indexOf(".focusRequester(typeRowRequester)")
        val sortAt = source.indexOf(".focusRequester(sortRowRequester)")
        assertTrue("painted order must be filter < type < sort", filterAt >= 0 && typeAt > filterAt && sortAt > typeAt)

        val filterRow = source.substring(filterAt, typeAt)
        assertTrue(
            "filter DOWN -> type, CALENDAR -> sort",
            filterRow.contains("state.filter == LibraryFilter.CALENDAR") &&
                filterRow.contains("sortRowRequester") &&
                filterRow.contains("typeRowRequester")
        )

        val typeRow = source.substring(typeAt, sortAt)
        assertTrue(
            "type UP -> filter and DOWN -> sort",
            typeRow.contains("Key.DirectionUp") &&
                typeRow.contains("filterRowRequester") &&
                typeRow.contains("Key.DirectionDown") &&
                typeRow.contains("sortRowRequester")
        )

        val sortRow = source.substring(sortAt, source.indexOf("Spacer(modifier = Modifier.height(14.dp))", sortAt))
        assertTrue(
            "sort UP -> type, CALENDAR -> filter",
            sortRow.contains("Key.DirectionUp") &&
                sortRow.contains("state.filter == LibraryFilter.CALENDAR") &&
                sortRow.contains("filterRowRequester") &&
                sortRow.contains("typeRowRequester")
        )
        assertFalse(
            "sort DOWN stays the existing geometric hand-off to the grid",
            sortRow.contains("Key.DirectionDown")
        )
    }

    @Test
    fun `C4 entry landing cancels on the first directional key`() {
        assertTrue(source.contains("viewerNavigatedDuringEntry = false"))
        assertTrue(source.contains("landFocusOn(topFocusRequester) { viewerNavigatedDuringEntry }"))
        assertTrue(
            "any directional KeyDown marks the viewer as navigating",
            source.contains("Key.DirectionUp ||") &&
                source.contains("Key.DirectionDown ||") &&
                source.contains("Key.DirectionLeft ||") &&
                source.contains("Key.DirectionRight")
        )
        val focus = File(findSourceRoot(), "com/kennyb1201/kbstream/ui/browse/BrowseReturnFocus.kt")
            .readText()
        assertTrue(
            "landFocusOn accepts a cancellation predicate and checks it before each retry",
            focus.contains("cancelled: () -> Boolean = { false }") &&
                focus.contains("if (cancelled()) return false")
        )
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
        error("no src/main/java found above ${System.getProperty("user.dir")}")
    }
}
