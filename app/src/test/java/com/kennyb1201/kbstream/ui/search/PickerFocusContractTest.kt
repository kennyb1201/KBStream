package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's D-pad, pinned from source (focus spec 2026-12-09).
 *
 * Reported: "on the new feature pick something the focus is a little wonky and
 * the shuffle pop up loses focus to the background", and then "Down skips the
 * mood row and the source row entirely".
 *
 * [PickerRulesTest] pins what the picker decides. This pins how the remote
 * walks it, which no unit test of a pure function can see: that the shuffle
 * popup is a real modal, where focus lands when it opens and when it closes,
 * and the exact row order Down follows. The arithmetic behind the row landings
 * is [nearestChipIndex] and [nearestCardIndex], and those are tested directly.
 *
 * Read from the source: these are Compose modifiers, focus requesters and
 * dialog windows, which need a device and a remote to press.
 */
class PickerFocusContractTest {

    private val screen: String by lazy { normalized(stripComments(source(SCREEN))) }

    /** The shuffle popup's composable, and nothing else in the screen. */
    private val popup: String by lazy {
        screen.substringAfter("private fun PickerShuffleOverlay(")
            .substringBefore("private fun posterUrlOf(")
    }

    /** The grid's composable, and nothing else in the screen. */
    private val grid: String by lazy {
        screen.substringAfter("private fun PickerGrid(")
            .substringBefore("private fun PickerTile(")
    }

    // ── 1. the popup is a modal ────────────────────────────────────────────

    @Test
    fun `the shuffle popup is a window of its own, not a box over the page`() {
        assertTrue(
            "the popup is a Dialog, which is the fence the report asked for: a " +
                "window of its own cannot hand a press to the page behind it",
            popup.contains("Dialog(")
        )
        assertTrue(
            "full screen, so its dim layer also takes the touch that used to " +
                "reach the page",
            popup.contains("usePlatformDefaultWidth = false")
        )
        assertTrue(
            "and a press outside the popup is not an answer: Close and Back are",
            popup.contains("dismissOnClickOutside = false")
        )
        assertTrue(
            "the panel is a focus group as well, so a direction this file did " +
                "not name is still bounded by the popup",
            popup.contains(".focusGroup()")
        )
        assertTrue(
            "every answer names its own edges, including the poster's",
            popup.contains(".focusProperties {")
        )
        assertTrue(
            "and the ends of the order consume the press instead of letting " +
                "focus search leave the popup: the control names ITSELF there",
            popup.contains("up = posterFocus") &&
                popup.contains("left = playFocus") &&
                popup.contains("right = notTonightFocus") &&
                popup.contains("down = closeFocus")
        )
    }

    // ── 2. opening lands on Play ───────────────────────────────────────────

    @Test
    fun `opening the popup lands on Play`() {
        assertTrue(
            "the answer it is on starts as Play",
            popup.contains("var held by remember { mutableStateOf(ShuffleAnswer.PLAY) }")
        )
        assertTrue(
            "and that answer is what the landing names, asked for at once and " +
                "then retried through the app's verified landing - a single ask " +
                "misses a window that is still taking focus",
            popup.contains("LaunchedEffect(candidate.key)") &&
                popup.contains("runCatching { requesters[held]?.requestFocus() }") &&
                popup.contains("landFocusOn(requesters[held])")
        )
    }

    // ── 3. a respin keeps the focus where the press was ────────────────────

    @Test
    fun `a respin re-lands on the answer the viewer is on`() {
        assertTrue(
            "each answer reports that the D-pad is on it",
            Regex(Regex.escape("held = ShuffleAnswer.")).findAll(popup).count() == 5
        )
        assertFalse(
            "the landing must not be pinned to the first composition: a respin " +
                "changes the pick, and resetting focus to Play under the " +
                "viewer's hand is exactly the report",
            popup.contains("LaunchedEffect(Unit) { landFocusOn(requesters[held]) }")
        )
        assertTrue(
            "it is keyed on the pick instead, so the new title re-lands the same " +
                "answer",
            popup.contains("LaunchedEffect(candidate.key)")
        )
    }

    // ── 4. close and back hand the D-pad back to Shuffle ───────────────────

    @Test
    fun `closing the popup puts focus back on the Shuffle chip`() {
        assertTrue(
            "one close path, and it hands the focus back through the app's " +
                "verified hand-back",
            screen.contains("val closeShuffle: () -> Unit = {") &&
                screen.contains("handFocusBack(shuffleFocus)")
        )
        assertTrue(
            "the Shuffle chip is the node it names",
            screen.contains("label = stringResource(R.string.picker_shuffle),") &&
                screen.contains(".focusRequester(shuffleFocus)")
        )
        assertTrue(
            "Close is that path",
            screen.contains("onClose = closeShuffle")
        )
        assertTrue(
            "and Back is the same path, after the poster's menu - the popup " +
                "closes before the picker, which is the order every other " +
                "surface uses",
            screen.contains("onDismissRequest = onBack") &&
                screen.contains("onBack = { if (menuFor != null) closeMenu() else closeShuffle() }")
        )
        assertTrue(
            "the screen's own Back uses it too",
            screen.contains("picked != null -> closeShuffle()")
        )
    }

    // ── 5. one row per press, in the order they are drawn ──────────────────

    @Test
    fun `Down walks runtime, mood, source, Shuffle, then the grid`() {
        assertTrue(
            "runtime to mood, and the header's Back chip above it",
            screen.contains(
                "focusRequesters = runtimeFocus, upRow = listOf(backFocus), downRow = moodFocus"
            )
        )
        assertTrue(
            "mood to source",
            screen.contains(
                "focusRequesters = moodFocus, upRow = runtimeFocus, downRow = sourceFocus"
            )
        )
        assertTrue(
            "source to Shuffle",
            screen.contains(
                "focusRequesters = sourceFocus, upRow = moodFocus, " +
                    "downRow = listOf(shuffleFocus)"
            )
        )
        assertTrue(
            "each chip names the nearest chip of the row it enters, not the " +
                "first one",
            screen.contains("upRow?.let { up = nearestChipRequester(it, index, row.size, self) }") &&
                screen.contains(
                    "downRow?.let { down = nearestChipRequester(it, index, row.size, self) }"
                )
        )
        assertTrue(
            "and Left/Right walk the row and stop at its ends, where the chip " +
                "names itself so the press cannot escape the row",
            screen.contains("left = row.getOrNull(index - 1) ?: self") &&
                screen.contains("right = row.getOrNull(index + 1) ?: self")
        )
    }

    @Test
    fun `Up from the grid walks rows, and only the top row exits to Shuffle`() {
        assertTrue(
            "top row cards name Shuffle as their Up, so only the top row " +
                "exits the grid (batch D1)",
            screen.contains("if (isTopRow) up = shuffleFocus")
        )
        assertTrue(
            "the row index feeds isTopRow from the painted grid",
            screen.contains("isTopRow = index < columns") ||
                screen.contains("isTopRow = row == 0")
        )
        assertTrue(
            "Shuffle names the source row above it",
            screen.contains("up = sourceFocus.getOrNull(0) ?: shuffleFocus")
        )
        assertTrue(
            "the chain's top is the header's own chip, named rather than found",
            screen.contains("down = firstChip ?: backFocus") &&
                screen.contains("firstChip = runtimeFocus.firstOrNull()")
        )
    }

    // ── the Back chip is reachable, not a dead control ─────────────────────

    @Test
    fun `the header's Back chip is in the chain, so a remote can reach it`() {
        assertTrue(
            "it has a requester of its own",
            screen.contains("val backFocus = remember { FocusRequester() }") &&
                screen.contains(".focusRequester(backFocus)")
        )
        assertTrue(
            "Up from the top chip row lands on it, one row up",
            screen.contains("upRow = listOf(backFocus)")
        )
        assertTrue(
            "and Down from it comes back to the first runtime chip",
            screen.contains("down = firstChip ?: backFocus")
        )
        assertTrue(
            "and the chip still closes the picker - the same callback, not a new " +
                "path",
            screen.contains("label = stringResource(R.string.picker_back_to_search),") &&
                screen.contains("onClick = onClose,")
        )
    }

    // ── 6. a filter change never loses the D-pad ───────────────────────────

    @Test
    fun `a card that leaves the offer hands focus to its nearest neighbour`() {
        assertTrue(
            "the grid remembers the card the D-pad is on",
            grid.contains("var focusedCard by remember { mutableStateOf<Pair<String, Int>?>(null) }")
        )
        assertTrue(
            "and asks only when that card is gone",
            grid.contains("if (candidates.any { it.key == was.first }) return@LaunchedEffect")
        )
        assertTrue(
            "the answer is the rule, not arithmetic at the call site",
            grid.contains("val index = nearestCardIndex(was.second, candidates.size)")
        )
        assertTrue(
            "the grid is put on that card first, so its node exists to be asked " +
                "for even when the viewer was scrolled deep into the list",
            grid.contains("runCatching { gridState.scrollToItem(index) }") &&
                grid.contains("landFocusOn(requester)")
        )
        assertTrue(
            "and the requesters belong to the grid, not to a card that may have " +
                "just left",
            grid.contains("val requesters = remember { mutableMapOf<String, FocusRequester>() }")
        )
    }

    // ── the arithmetic the rows are wired from ─────────────────────────────

    @Test
    fun `the nearest chip is the same relative position, clamped to the row`() {
        // Runtime (4 chips) down into mood (6): each slot maps to its neighbours.
        assertEquals(0, nearestChipIndex(0, 4, 6))
        assertEquals(2, nearestChipIndex(1, 4, 6))
        assertEquals(3, nearestChipIndex(2, 4, 6))
        assertEquals(5, nearestChipIndex(3, 4, 6))
        // And back up again.
        assertEquals(0, nearestChipIndex(0, 6, 4))
        assertEquals(1, nearestChipIndex(1, 6, 4))
        assertEquals(3, nearestChipIndex(5, 6, 4))
        // The source row into the Shuffle chip: a one-chip row is always 0.
        assertEquals(0, nearestChipIndex(3, 4, 1))
        // Out-of-range input is clamped rather than answering "nowhere".
        assertEquals(3, nearestChipIndex(99, 7, 4))
        assertEquals(-1, nearestChipIndex(0, 4, 0))
        assertEquals(0, nearestChipIndex(0, 0, 3))
    }

    @Test
    fun `a title leaving the offer lands on the nearest remaining card`() {
        assertEquals(3, nearestCardIndex(3, 10))
        assertEquals(7, nearestCardIndex(7, 8))
        assertEquals(9, nearestCardIndex(12, 10))
        assertEquals(2, nearestCardIndex(5, 3))
        assertEquals(-1, nearestCardIndex(0, 0))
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
        const val SCREEN = "com/kennyb1201/kbstream/ui/search/PickerScreen.kt"
    }
}
