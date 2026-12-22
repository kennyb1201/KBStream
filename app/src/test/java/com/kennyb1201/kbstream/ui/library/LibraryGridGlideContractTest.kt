package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hold to glide on the Library grid (2026-12-05, the all-screens pass).
 *
 * The field wish behind it: Home glides, every other screen walks. The Library is
 * the first screen after Home, and it is a POSTER GRID - the one shape Home's
 * glide never had to land on. Its cells are keyed by dedupe key, not by index, and
 * the screen's first focusable subtree is the sort/filter strip, so a glide that
 * lands nowhere does not stay nowhere: the framework's next focus pass puts the
 * D-pad on the strip above the grid. That is the guide's failure and it is pinned
 * here as the thing this wiring must not do.
 *
 * What is pinned, in source shape (the same way the guide's focus pins read it):
 *
 *  - the grid carries [rememberHoldToGlide] on its own `gridState`, vertical axis,
 *  - the switch is the Settings one Home reads, read once per entry so it cannot
 *    flip under a hold,
 *  - the landing resolves index -> dedupe key -> this card's requester, retries
 *    on the browse-return constants, and has no header/strip fallback,
 *  - the frame session is the Library's own label and is closed on dispose,
 *  - and the grid surface lands on the first cell whose top edge is inside the
 *    viewport, so a skim does not stop on half a poster.
 */
class LibraryGridGlideContractTest {

    private val library by lazy { source(LIBRARY) }
    private val glide by lazy { source(HOLD_TO_GLIDE) }
    private val landing by lazy {
        source("com/kennyb1201/kbstream/ui/library/LibraryFocusLanding.kt")
    }

    /** The grid call itself, from its own composable's modifier to the items. */
    private val grid: String by lazy {
        library.slice("LazyVerticalGrid(\n        columns = GridCells.Adaptive", "itemsIndexed(")
    }

    @Test
    fun `the grid glides on its own state, on the vertical axis`() {
        assertTrue(
            "the grid's modifier carries the glide hook",
            grid.contains("rememberHoldToGlide(")
        )
        assertTrue(
            "on the screen's grid state, not a state re-created here",
            grid.contains("gridState = gridState,")
        )
        assertTrue(
            "vertical only: a grid's rows fit the pane, so Left/Right stay steps - " +
                "and a horizontal glide would take the axis a future row-scroller needs",
            grid.contains("axis = GlideAxis.Vertical,") &&
                !grid.contains("axis = GlideAxis.Horizontal,")
        )
    }

    @Test
    fun `the switch is Home's, read once per entry`() {
        assertTrue(
            "the same Settings switch Home's rails read, taken from the context the " +
                "composition already has - a LocalContext read inside remember{} is a " +
                "@Composable call from a non-composable lambda",
            library.contains("val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }")
        )
        assertTrue(
            "and it is handed to the hook unchanged",
            grid.contains("enabled = holdToGlide,")
        )
    }

    @Test
    fun `the landing goes through the key, and never to the strip`() {
        assertTrue(
            "the landed index is handed to the shared observed landing helper",
            grid.contains("landLibraryGrid(") &&
                grid.contains("LibraryGridPolicy.FixedIndex(index)")
        )
        assertTrue(
            "which re-resolves the card by current dedupe key and asks its requester",
            landing.contains("libraryGridTargetKey(items, index)") &&
                landing.contains("cardFocusRequesters[key]")
        )
        assertTrue(
            "a failed request is retried on the browse-return constants, never a single accept",
            landing.contains("attempts < BROWSE_RETURN_FOCUS_STEPS") &&
                landing.contains("delay(BROWSE_RETURN_FOCUS_DELAY_MS)") &&
                landing.contains("streak >= 2")
        )
        assertFalse(
            "the grid keeps no private single-accept ask loop",
            grid.contains("cardFocusRequesters[key]?.requestFocus()")
        )
        assertFalse(
            "there is no focus request against the strip or the screen's top requester: " +
                "the guide's loss-to-the-top-buttons arrived exactly that way",
            grid.contains("topFocusRequester") || grid.contains("returnFocusRequester")
        )
    }

    @Test
    fun `the frame session is the library's own and it is closed`() {
        assertTrue(
            "the glide opens a session under the Library's label",
            library.contains("UiFrameTrace.noteGlideActive(glideActive.value, label = \"library-glide\")")
        )
        assertTrue(
            "and closes it on dispose, so a Back out of the grid cannot leave it open",
            library.contains(
                "onDispose { UiFrameTrace.noteGlideActive(false, label = \"library-glide\") }"
            )
        )
    }

    @Test
    fun `the grid surface lands on the top row that is not clipped`() {
        assertTrue(
            "the grid overload exists, keyed by a landed INDEX because requesters are per key",
            glide.contains("onLandedIndex: (Int) -> Unit")
        )
        assertTrue(
            "it takes the first cell whose top edge is inside the viewport",
            glide.contains("firstOrNull { cell -> cell.offset.y >= 0 }")
        )
        assertTrue(
            "falling back to the first visible cell only when every cell is clipped",
            glide.contains("?: info.visibleItemsInfo.firstOrNull()")
        )
    }

    @Test
    fun `the list surface still lands from the list's own layout info`() {
        assertTrue(
            "Home's overload is untouched: same layout info, same onLanded",
            glide.contains("onLand = { onLanded(state.layoutInfo) }")
        )
        assertTrue(
            "and the landing happens only while the list still holds focus",
            glide.contains("if (landAfterLoop && listHasFocus) onLand()") &&
                glide.contains("if (land && listHasFocus) onLand()")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("missing start marker: $startMarker", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("missing end marker: $endMarker", end > start)
        return substring(start, end)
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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val LIBRARY = "com/kennyb1201/kbstream/ui/library/LibraryScreen.kt"
        const val HOLD_TO_GLIDE = "com/kennyb1201/kbstream/ui/home/HoldToGlide.kt"
    }
}
