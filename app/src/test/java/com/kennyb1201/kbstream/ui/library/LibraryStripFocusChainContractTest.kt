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
 * focusable - the filter row.
 *
 * The goal-chain pins that used to live here (row-group requesters, handler
 * strings, and the "sort DOWN absent" pin) were removed when the strip moved to
 * chip-level addressing: those source-text assertions stayed green through the
 * broken D-pad walk, and the sort-DOWN absence they pinned was itself the trap.
 * The live walk is covered by a Compose key-event test; the two source pins left
 * here state invariants that cannot be expressed as a single walk step: the
 * hoisted row states (C1) and the entry-landing directional cancel (C4).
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
