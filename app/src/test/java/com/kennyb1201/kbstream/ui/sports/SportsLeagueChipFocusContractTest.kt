package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sports hub's league chips (focus fix, 2026-12-10).
 *
 * Two faults, both of them in the row's D-pad rather than in its data:
 *
 *  - The row scrolled to the selected tab on EVERY selection, so a chip the
 *    viewer pressed with OK was put at the row's leading edge: the whole strip
 *    slid under the ring and the chip they were on ended up somewhere else. A
 *    selection the row is already showing needs no scroll, which is the browse
 *    chips' own rule ([browseChipNeedsReveal]).
 *  - The row's ends did not hold. `focusGroup()` bounds a search, it does not
 *    stop Left on the first chip or Right on the last one from leaving the
 *    strip for the header or the slate below. The ends now name the chip
 *    itself, so the press is consumed there.
 *
 * [com.kennyb1201.kbstream.ui.search.BrowseRulesTest] pins the reveal arithmetic;
 * this pins the wiring, which is a Compose modifier and needs a device to press.
 */
class SportsLeagueChipFocusContractTest {

    private val sports: String by lazy { normalized(stripComments(source(HUB))) }

    /** The league tab row, and nothing else in the hub. */
    private val row: String by lazy {
        sports.substringAfter("private fun LeagueTabRow(")
            .substringBefore("private fun SportsSearchField(")
    }

    @Test
    fun `a chip the viewer pressed is not scrolled out from under the ring`() {
        assertTrue(
            "the row asks what it has laid out right now, which is what makes " +
                "\"already showing\" answerable",
            row.contains("val showing = state.layoutInfo.visibleItemsInfo.map { it.index }")
        )
        assertTrue(
            "and the scroll is behind the reveal rule",
            row.contains("if (browseChipNeedsReveal(selectedIndex, showing)) {") &&
                row.contains("state.scrollToItem(selectedIndex)")
        )
        assertFalse(
            "the unconditional scroll to the selection is the strip sliding under " +
                "the ring, so it must be gone",
            row.contains("if (selectedIndex >= 0) state.scrollToItem(selectedIndex)")
        )
        assertTrue(
            "the selection is still reported AFTER the reveal decision, so the " +
                "screen's entry claim is re-armed for a restored deep tab",
            row.indexOf("onSelectionPlaced()") > row.indexOf("browseChipNeedsReveal(")
        )
    }

    @Test
    fun `the strip holds at both ends`() {
        assertTrue(
            "every chip has a requester the ends can name",
            row.contains("val ownFocus = remember(league.path) { FocusRequester() }") &&
                row.contains(".focusRequester(chipFocus)")
        )
        assertTrue(
            "Left on the first chip asks for that chip",
            row.contains("if (index == 0) left = chipFocus")
        )
        assertTrue(
            "and Right on the last one does the same",
            row.contains("if (index == leagues.lastIndex) right = chipFocus")
        )
        assertTrue(
            "the edge is decided from the chip's own position in the list",
            row.contains("itemsIndexed(leagues, key = { _, league -> league.path }) { index, league ->")
        )
    }

    @Test
    fun `the selected chip still carries the hub's entry requester`() {
        assertTrue(
            "the screen's requester is used when this chip is the selected one, " +
                "and the chip's own otherwise",
            row.contains(
                "val chipFocus = if (selected && selectedFocusRequester != null) " +
                    "{ selectedFocusRequester } else { ownFocus }"
            )
        )
        assertFalse(
            "the per-chip requester is made unconditionally: a remember behind a " +
                "condition is a slot table it cannot survive",
            row.indexOf("remember(league.path)") > row.indexOf("if (selected &&")
        )
    }

    private fun source(relativePath: String): String =
        File(findMainSourceRoot(), relativePath).readText()

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    return candidate
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val HUB = "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt"
    }
}
