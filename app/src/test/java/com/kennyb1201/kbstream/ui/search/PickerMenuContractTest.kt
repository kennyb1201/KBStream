package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's long-press menu (spec 2026-12-09).
 *
 * Kenny: "add our long press menu to the picksomething". The poster surfaces all
 * open the shared `PosterContextMenu`; the picker's tiles passed no
 * `onLongClick`, so a hold there did nothing - the one dead poster in the app.
 *
 * Pinned from source, because the menu itself is a Compose overlay no plain
 * JVM test can press: which rows it is built from, that the tile tells a press
 * from a hold, that closing hands focus back to the tile, that the two actions
 * whose answer is visible in the grid are wired to a live refresh, and that the
 * shuffle's poster has the same menu rather than a silent nothing.
 */
class PickerMenuContractTest {

    private val screen by lazy { source("com/kennyb1201/kbstream/ui/search/PickerScreen.kt") }
    private val viewModel by lazy { source("com/kennyb1201/kbstream/ui/search/PickerViewModel.kt") }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    // ── 1. the menu is the app's, with the app's rows ──────────────────────

    @Test
    fun `a held tile opens the shared poster menu`() {
        assertTrue(
            "the grid's tiles take a hold at all - the field report was a tile that ignored it",
            screen.contains("onLongClick = onLongPress")
        )
        assertTrue(
            "and the menu it opens is the one every other poster surface uses",
            screen.contains("PosterContextMenu(")
        )
        listOf(
            "R.string.action_go_to_details",
            "trailerMenuAction(",
            "watchedMenuLabel(",
            "R.string.picker_not_tonight"
        ).forEach { row ->
            assertTrue("the standard rows include $row", screen.contains(row))
        }
    }

    @Test
    fun `closing the menu puts focus back on the tile it came from`() {
        assertTrue(
            "the tile keeps its own requester, made per candidate key - from " +
                "the grid's registry since the focus spec of 2026-12-09, which is " +
                "what lets a filter change name the card that takes a gone " +
                "one's place",
            screen.contains("val tileFocus = remember(candidate.key) {") &&
                screen.contains("requesters.getOrPut(candidate.key) { FocusRequester() }") &&
                screen.contains("focusRequester = tileFocus")
        )
        assertTrue(
            "and the menu is given that requester when it opens",
            screen.contains("onLongPress = { onLongPress(candidate, tileFocus) }")
        )
        assertTrue(
            "a close asks for it again, one frame after the scrim is gone",
            screen.contains("awaitFrame()") &&
                screen.contains("runCatching { menuRequester?.requestFocus() }")
        )
        assertTrue(
            "Back closes the menu before it closes what the menu is over",
            screen.contains("menuFor != null -> closeMenu()")
        )
    }

    // ── 2. watched marking reaches the grid ────────────────────────────────

    @Test
    fun `marking watched from the menu repaints the marker`() {
        assertTrue(
            "the row reports the state the badge already shows",
            screen.contains("candidate.watch == PickerWatch.COMPLETE") &&
                screen.contains("onWatched(!isWatched)")
        )
        val setWatched = viewModel.substringAfter("internal fun setWatched(")
            .substringBefore("/**\n     * \"Not tonight\" for one tile")
        assertTrue(
            "the same repository every badge reads answers the write",
            setWatched.contains("watchedStatus.markWatchedLocal(") &&
                setWatched.contains("watchedStatus.markUnwatchedLocal(")
        )
        assertTrue(
            "and the badge pass runs again rather than answering from the verdict " +
                "it just replaced",
            setWatched.contains("marked.clear()") && setWatched.contains("markWatched()")
        )
    }

    // ── 3. the library rows are the shared ones ────────────────────────────

    @Test
    fun `the menu carries the library rows with both ids`() {
        assertTrue(
            "the shared rows draw themselves from the target, so the picker passes it",
            screen.contains("libraryTarget = LibraryAddTarget(")
        )
        assertTrue(
            "with the candidate's id split the way every other menu splits it",
            screen.contains("com.kennyb1201.kbstream.data.library.LibraryIds.split(candidate.id)")
        )
    }

    // ── 4. a press is still a press ────────────────────────────────────────

    @Test
    fun `the short press still opens Detail and does not also fire the menu`() {
        assertTrue(
            "the click is the Detail page",
            screen.contains("onClick = { onOpen(candidate) }")
        )
        assertTrue(
            "the hold is handed to the card, which tells the two gestures apart " +
                "itself - the tile adds no click of its own",
            screen.contains("onLongClick = onLongPress")
        )
        assertFalse(
            "and the tile does not wrap the card in a second clickable, which is " +
                "how a hold would also fire the press",
            screen.contains("combinedClickable(onClick = { onOpen(candidate) }")
        )
    }

    // ── 5. the shuffle's poster is not a dead hold ─────────────────────────

    @Test
    fun `the shuffle popup's poster opens the same menu`() {
        val overlay = screen.substringAfter("private fun PickerShuffleOverlay(")
            .substringBefore("/**\n * The grid tile's long-press menu")
        assertTrue(
            "the popup takes a hold and passes it to its poster, with the " +
                "poster's own requester (focus spec 2026-12-09, follow-up: the " +
                "menu hands focus back to the poster it was opened on)",
            overlay.contains("onLongPress: (FocusRequester) -> Unit") &&
                overlay.contains("onLongClick = { onLongPress(posterFocus) }")
        )
        assertTrue(
            "and the screen hands it the same menu state the grid uses",
            screen.contains("onLongPress = { requester -> openMenu(candidate, requester) }")
        )
        assertTrue(
            "Details, Respin and Not tonight stay the popup's own answers. Each " +
                "chip names its D-pad edges now (focus spec 2026-12-09), and the " +
                "first label says what it actually does (batch I7), so the row is " +
                "the same.",
            overlay.contains("label = stringResource(R.string.picker_details),") &&
                overlay.contains("onClick = onDetails,") &&
                overlay.contains("label = stringResource(R.string.picker_respin),") &&
                overlay.contains("onClick = onRespin,") &&
                overlay.contains("label = stringResource(R.string.picker_not_tonight),") &&
                overlay.contains("onClick = onNotTonight,")
        )
    }

    @Test
    fun `not tonight removes the tile it was pressed on`() {
        val hide = viewModel.substringAfter("internal fun hideForTonight(")
            .substringBefore("/** \"Not tonight\": seven days out of the picker")
        assertTrue(
            "the same seven-day store the shuffle's answer writes",
            hide.contains("PickerNotTonight.hide(context, candidate.key)")
        )
        assertTrue(
            "the hidden set is re-read, so the offer drops the tile at once",
            hide.contains("_hidden.value = PickerNotTonight.live(context)")
        )
    }
}
