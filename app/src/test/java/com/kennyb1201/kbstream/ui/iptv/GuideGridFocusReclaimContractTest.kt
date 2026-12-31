package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid's focus reclaim, pinned from the sources (2026-12-05).
 *
 * The field report: "scrolling through the guide cells I'm still losing focus
 * to the top grid / eye / sports / search button". The guide's header is the
 * screen's FIRST focusable subtree, so every focus pass that has to PICK a node
 * - a focused cell disposed by a scroll, a handoff that gave up, the framework
 * restarting focus on this platform - puts the D-pad there, and the viewer never
 * pressed Up.
 *
 * Two things follow, and they are what this file pins:
 *
 *  - a gain that arrives on the header is only expected when the grid asked for
 *    it (an Up out of the first row, the channel column's first row or the
 *    sidebar's first group); every other gain is reclaimed to the grid's own
 *    home - the remembered cell asked directly, the pending landing as the
 *    fallback - and the gain itself is now the button's own focus state, so a
 *    row that never held the D-pad cannot send the grid chasing it, and
 *  - a handoff that gives up no longer leaves focus NOWHERE - which is the same
 *    bug one step earlier - but lands the row's always-composed channel cell,
 *    and says which row took it.
 *
 * Hit-test style, like the header trap's own contract test: this module has no
 * Compose test harness, so the shape is asserted and the field settles it.
 */
class GuideGridFocusReclaimContractTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
    private val screen = source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")

    private val header = screen.slice("private fun GuideHeader(", "private fun GuideHeaderClock(")
    private val headerCall = screen.slice("GuideHeader(", "Spacer(modifier = Modifier.height(14.dp))")

    /** The reclaim itself: the unexpected gain and the asked-for one. */
    private val reclaim = grid.slice(
        "LaunchedEffect(headerGainSignal)",
        "// ENTRY-FOCUS F1b/F1c: the grab itself"
    )

    /** The give-up tail of the pending landing. */
    private val giveUp = grid.slice(
        "if (landed) return@LaunchedEffect",
        "// F1b: the sidebar has to be composed"
    )

    // ── C1: the header reports the gain, the screen counts it ──────────────

    @Test
    fun `the header row reports a focus gain without touching its buttons`() {
        // 2026-12-05, superseded by the field paste: the row's aggregate
        // ("hasFocus", i.e. some descendant has it) reported gains while the
        // D-pad was still on a grid cell, and each of those sent the grid
        // re-scrolling to the cell it never left. The gain is now the BUTTON's
        // own focus node, so this pin reads that instead of the row's.
        assertTrue(
            "C1a: the gain is the button's own focus state, not the row's aggregate",
            header.contains("val buttonGain: Modifier = if (onButtonFocusGain != null)") &&
                header.contains("if (state.isFocused && !headerHeldFocus.value)") &&
                header.contains("onButtonFocusGain()")
        )
        assertTrue(
            "C1b: and every one of the six buttons carries it, so whichever " +
                "button takes the D-pad is the one that reports",
            header.countOccurrences(".then(buttonGain)") == 6
        )
        assertTrue(
            "C1b2: a walk between two buttons is still not a gain - the row " +
                "clears the held flag only when the whole subtree loses focus",
            header.contains("if (!state.hasFocus) headerHeldFocus.value = false") &&
                header.contains(".then(buttonBlurWatcher),")
        )
        assertFalse(
            "C1c: no per-button focus plumbing - the buttons keep their one DOWN handler",
            header.contains("FocusRequester()")
        )
        assertTrue(
            "C1d: the screen bumps the counter, grid only",
            screen.contains("var gridHeaderFocusSignal by remember { mutableStateOf(0) }") &&
                headerCall.contains("onButtonFocusGain = if (guideView == GuideViewMode.GRID) {") &&
                headerCall.contains("{ gridHeaderFocusSignal += 1 }")
        )
        assertTrue(
            "C1e: and the counter is what the grid reads",
            screen.contains("headerGainSignal = gridHeaderFocusSignal,") &&
                grid.contains("headerGainSignal: Int = 0,")
        )
    }

    // ── C2: an unexpected gain is reclaimed through the normal landing ─────

    @Test
    fun `an unasked gain goes back through the pending landing`() {
        assertTrue(
            "C2a: the effect is keyed on the counter, so one gain is one reclaim",
            grid.contains("LaunchedEffect(headerGainSignal) {") &&
                reclaim.contains("if (headerGainSignal <= 0) return@LaunchedEffect")
        )
        assertTrue(
            "C2b: the reclaim is the ordinary pending focus - scroll the row, ask " +
                "the cell with retries - not a second route into the grid",
            reclaim.contains(
                "pendingFocus = GridPendingFocus(rowIndex, cell?.id, channelFocus = cell == null)"
            )
        )
        assertTrue(
            "C2c: the remembered home is what it reclaims",
            reclaim.contains("val rowIndex = focusedRow.coerceIn(0, rows.lastIndex)") &&
                reclaim.contains("rows.getOrNull(rowIndex)?.cells?.firstOrNull { it.id == id }")
        )
        assertTrue(
            "C2d: a reclaim says so, with the home it landed on",
            reclaim.contains("grid focus-reclaim signal=\$headerGainSignal row=\$rowIndex") &&
                reclaim.contains(
                    "home=\${if (cell == null) \"channel\" else \"cell\"}"
                )
        )
        assertTrue(
            "C2f: the cell the viewer was on is asked DIRECTLY first - the pending " +
                "landing animates the row list and the time axis, and the field paste " +
                "caught it re-scrolling the grid for a cell focus had never left",
            reclaim.contains("val directRequester = cell?.let { cellRequesters[it.id] }") &&
                reclaim.contains("cell=\${cell.id} home=cell direct=true")
        )
        assertTrue(
            "C2e: the sidebar is a home of its own (F1e), so a viewer in the group " +
                "list is reclaimed there",
            reclaim.contains("if (sidebarVisible && focusHome == GridFocusHome.SIDEBAR) {") &&
                reclaim.contains("pendingSidebarFocus = true") &&
                reclaim.contains("grid focus-reclaim signal=\$headerGainSignal home=sidebar")
        )
    }

    // ── C3: the one gain the grid asked for is not reclaimed ───────────────

    @Test
    fun `the three Up exits arm the handoff, so the header stays reachable`() {
        // 2026-12-06: the exits still arm the handoff, but the ask behind it is
        // no longer a one-shot whose result BECAME the flag. A request that
        // landed on a frame where the header's node was not attached returned
        // false, the press was consumed anyway, and focus did not move - the
        // field's "I have to press Up several times". Each exit now arms the
        // handoff and raises a retried ask ([headerFocusAsks]), so what is
        // counted here is the pair.
        val askSites =
            Regex("^\\s+askHeaderFocus\\(\\)$", RegexOption.MULTILINE)
                .findAll(grid)
                .count()
        assertEquals(
            "C3a: one ask per Up exit - the cell column, the channel column " +
                "and the sidebar",
            askSites,
            3
        )
        assertTrue(
            "C3a2: the ask arms the handoff before it asks, because the gain can " +
                "arrive from inside a successful request",
            grid.contains("headerHandoff = true\n        if (runCatching {")
        )
        assertTrue(
            "C3b: and the ask is retried across frames instead of dying on the " +
                "first miss",
            grid.slice("LaunchedEffect(headerFocusAsks)", "grid header focus asks=")
                .countOccurrences("while (!landed && attempts < PENDING_FOCUS_ATTEMPTS)") == 1
        )
        assertTrue(
            "C3b2: an ask that never lands clears the handoff, so it cannot " +
                "swallow the next real loss",
            grid.contains("if (!landed) headerHandoff = false")
        )
        assertTrue(
            "C3c: and the gain it caused is consumed exactly once",
            reclaim.contains("if (headerHandoff) {") &&
                reclaim.contains("headerHandoff = false") &&
                reclaim.contains("grid header gain asked signal=\$headerGainSignal")
        )
        assertTrue(
            "C3d: the reclaim cannot swallow the Up that left the grid - it stands " +
                "down before the grid check",
            reclaim.indexOf("if (headerHandoff) {") < reclaim.indexOf("if (!gridOwnedFocus")
        )
    }

    // ── C4: a give-up lands inside the grid, never nowhere ─────────────────

    @Test
    fun `a handoff that gives up lands the row's channel cell`() {
        assertTrue(
            "C4a: the target row first, the row on screen as the last resort",
            giveUp.contains("val homeRows = listOfNotNull(") &&
                giveUp.contains("rows.getOrNull(target.rowIndex),") &&
                giveUp.contains("rows.getOrNull(rowListState.firstVisibleItemIndex")
        )
        assertTrue(
            "C4b: through the channel column's own requester, which is composed " +
                "with the row",
            giveUp.contains("val requester = channelRequesters[home.channelKey] ?: continue")
        )
        assertTrue(
            "C4c: and the focus state follows the landing",
            giveUp.contains("focusedCellId = null") &&
                giveUp.contains("focusHome = GridFocusHome.CHANNEL")
        )
        assertTrue(
            "C4d: the give-up line now says what took the press",
            giveUp.contains("reclaim=") &&
                giveUp.contains("reclaimed = \"channel row=\$index\"")
        )
        assertFalse(
            "C4e: it is not a second attempt loop - the bounded retry above still " +
                "owns the ask",
            giveUp.contains("while (attempts")
        )
    }

    // ── C6: a walk inside the header is not a loss (2026-12-07) ─────────────

    @Test
    fun `a second gain in the visit the grid opened is a walk`() {
        // The field: "right from the grid/list button sometimes shoots me back
        // down into the cells", pasted as `grid header gain asked signal=28`
        // followed one press later by `grid focus-reclaim signal=29
        // home=sidebar`. The Up was honoured; the Right that followed was
        // treated as a second, unasked gain and reclaimed. The visit the ask
        // opens now outlives its first gain.
        assertTrue(
            "C6a: the asked gain opens a visit, it does not stand alone",
            reclaim.contains("headerVisitHeld = true")
        )
        assertTrue(
            "C6b: and a later gain in that visit returns before any reclaim",
            reclaim.contains("if (headerVisitHeld) return@LaunchedEffect") &&
                reclaim.indexOf("if (headerVisitHeld) return@LaunchedEffect") <
                reclaim.indexOf("if (!gridOwnedFocus")
        )
        assertTrue(
            "C6c: the visit closes on every landing into the grid - the channel " +
                "column, the cells and the sidebar are all of the homes it has - so " +
                "the next stray gain is still reclaimed",
            grid.countOccurrences("headerVisitHeld = false") == 3
        )
        assertTrue(
            "C6d: and it is not a second handoff: the one Up ask still arms one flag, " +
                "so a press that could not land cannot leave two armed",
            grid.countOccurrences("headerHandoff = true") == 1
        )
    }

    // ── C7: the channel home is asked, not scrolled to (2026-12-07) ─────────

    @Test
    fun `the reclaim asks the channel column in the same frame`() {
        // The TCL paste: four unasked gains in a row, every one logged
        // `grid focus-reclaim … home=channel direct=false` with nothing between
        // them. Each reclaim went through the pending landing - scroll the row
        // list, retry across frames - and the next press cancelled it, so focus
        // never left the header and the viewer could not get back into the grid.
        assertTrue(
            "C7a: the channel column of the focused row is asked directly",
            reclaim.contains(
                "val channelRequester = rows.getOrNull(rowIndex)?.let " +
                    "{ channelRequesters[it.channelKey] }"
            ) && reclaim.contains("runCatching { channelRequester.requestFocus() }")
        )
        assertTrue(
            "C7b: and landing there is visible in the paste as its own path, " +
                "carrying the cell it could not take",
            reclaim.contains("cell=\${cell?.id} home=channel direct=true")
        )
        assertTrue(
            "C7c: landing on the channel means the row no longer holds a cell, so " +
                "the remembered cell is cleared",
            reclaim.contains("focusedCellId = null")
        )
        assertTrue(
            "C7d: the pending landing is still the last resort, unchanged",
            reclaim.contains(
                "pendingFocus = GridPendingFocus(rowIndex, cell?.id, channelFocus = cell == null)"
            )
        )
    }

    // ── C8: a press's own landing owns focus while it runs ─────────────────

    @Test
    fun `a reclaim stands down for a landing a press posted`() {
        // On the TCL paste a page press caused the gain that started the reclaim,
        // and the reclaim then posted its own pending target over the page's -
        // focus ended on the channel column instead of the new window's first
        // cell. The entry grab already stands down for a handoff in flight (F2b);
        // the reclaim now does too, and the landing says when it is running.
        assertTrue(
            "C8a: the landing marks itself in flight",
            grid.contains("landingInFlight = true")
        )
        assertTrue(
            "C8b: and clears it however it ends - every suspension is inside the " +
                "try, the row's own scroll included",
            grid.contains("try {\n            // Inside the try, with everything else that can suspend") &&
                grid.contains("pendingScrollCellId = null\n            landingInFlight = false")
        )
        assertTrue(
            "C8c: and the reclaim returns before it can clobber that target",
            reclaim.contains("if (landingInFlight) return@LaunchedEffect") &&
                reclaim.indexOf("if (landingInFlight) return@LaunchedEffect") <
                reclaim.indexOf("if (sidebarVisible && focusHome == GridFocusHome.SIDEBAR)")
        )
    }

    // ── C5: nothing else about the header changed ──────────────────────────

    @Test
    fun `Up still reaches the header and the list view reports nothing`() {
        assertTrue(
            "C5a: Up out of the first row still asks the screen's header requester",
            grid.contains("headerFocusRequester.requestFocus()") &&
                screen.contains("headerFocusRequester = viewToggleFocusRequester")
        )
        assertTrue(
            "C5b: the watcher is grid only, so the list bumps nothing",
            headerCall.contains("onButtonFocusGain = if (guideView == GuideViewMode.GRID) {") &&
                headerCall.contains("{ gridHeaderFocusSignal += 1 }")
        )
        assertTrue(
            "C5c: the header still takes no Up/Left/Right of its own - DOWN is all " +
                "the buttons ever handled",
            header.contains("Key.DirectionDown") &&
                !header.contains("Key.DirectionUp") &&
                !header.contains("Key.DirectionLeft") &&
                !header.contains("Key.DirectionRight")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    private fun String.countOccurrences(needle: String): Int {
        var count = 0
        var at = indexOf(needle)
        while (at >= 0) {
            count++
            at = indexOf(needle, at + needle.length)
        }
        return count
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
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
}
