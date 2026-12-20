package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid's entry focus grab (spec F1-F2, T1-T4), pinned from the sources.
 *
 * The field report: the guide opened with the persisted grid view and nothing
 * moved - no scrolling, no focus, every D-pad press falling on no handler -
 * while a list->grid toggle fixed it. The cause is in §1: the list has had an
 * 8-frame entry grab for a while, the grid never had one, and on direct entry
 * focus starts nowhere.
 *
 *  - the grab is armed by the SCREEN, once per guide composition, and never on
 *    the view toggle (F1a, F2a, T1, T4),
 *  - it waits for the rows and retries like the list's, landing on the selected
 *    group's sidebar row - or the first channel cell when the sidebar is
 *    hidden (F1b/F1c, T2, T3),
 *  - it stands down for a header return or an in-grid handoff in flight, and
 *    for a return from a player (F2b/F2c, T4).
 *
 * Source-reading style, like the guide's other contract tests: this module has
 * no Compose test harness, so the shape is asserted and S1-S4 settle it.
 */
class GuideGridEntryFocusContractTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
    private val screen = source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
    private val viewModel = source("com/kennyb1201/kbstream/ui/iptv/IptvViewModel.kt")

    /** The screen's arming: the flag and the one effect that sets it. */
    private val arming = screen.slice(
        "var gridEntryFocusArmed by remember",
        // F4a's span comment follows the arming, and is where this slice stops.
        "// F4a: nothing reads the grid's span any more"
    )

    /** The grid's grab effect and its retry loop. */
    private val grab = grid.slice(
        "LaunchedEffect(entryFocusArmed, rows)",
        // F1.4 adds a separate sidebar effect after the grab; stop before it.
        "// F1.4 (spec 2026-12-17): entry focus lands on the group sidebar"
    )

    /** The screen's call into the grid: what it passes down. */
    private val call = screen.slice(
        "entryFocusArmed = gridEntryFocusArmed",
        "sidebarVisible = gridSidebarVisible,"
    )

    /** The List/Grid toggle's own button handling. */
    private val toggle = screen.slice(
        "onToggleView = {",
        "viewToggleRequester = viewToggleFocusRequester,"
    )

    /** The position save every live play passes through. */
    private val playHandoff = screen.slice(
        "fun rememberGuidePosition(",
        "fun resolveChannelNumber("
    )

    // ── T1: arms once on guide open in grid, disarms after landing ──────────

    @Test
    fun `the grab arms once per guide open in grid view and disarms after it runs`() {
        assertTrue(
            "F1a: one flag, off until the screen arms it",
            screen.contains("var gridEntryFocusArmed by remember { mutableStateOf(false) }")
        )
        assertTrue(
            "F1a: armed by the screen's once-per-composition effect, in grid view",
            arming.contains("LaunchedEffect(Unit) {") &&
                arming.contains(
                    "if (guideView == GuideViewMode.GRID && !fromPlayback) gridEntryFocusArmed = true"
                )
        )
        assertEquals(
            "F1a/F3: the once-per-open grab plus the overlay's playing-channel re-arm",
            2,
            screen.countOccurrences("gridEntryFocusArmed = true")
        )
        assertTrue(
            "F1a: the grid consumes the flag, so it cannot re-fire mid-session",
            call.contains("entryFocusArmed = gridEntryFocusArmed") &&
                call.contains("onEntryFocusDone = { gridEntryFocusArmed = false }")
        )
        assertTrue(
            "F1b: the grab is keyed on (armed, rows) - the rows arrive after the grid",
            grab.startsWith("LaunchedEffect(entryFocusArmed, rows)") &&
                grab.contains("if (!entryFocusArmed || rows.isEmpty()) return@LaunchedEffect")
        )
        assertEquals(
            "F1a: consumed on the landed path and on the give-up path, never left armed",
            2,
            grab.countOccurrences("onEntryFocusDone()")
        )
    }

    // ── T2: entry with rows still loading lands in the grid ──────────────────

    @Test
    fun `an entry lands on the selected group's sidebar row`() {
        // F6 (spec 2026-12-10) landed the channel column and this test pinned
        // that. REVERSED 2026-12-12: Kenny wants entry on the group sidebar,
        // because RIGHT from the sidebar is what collapses the groups bar.
        assertTrue(
            "F2 2026-12-12: entry lands the SELECTED GROUP row",
            grab.contains("val sidebarTarget = if (!overlayMode && sidebarVisible)") &&
                grab.contains("groups.getOrNull(groups.indexOf(selectedGroup).coerceAtLeast(0))")
        )
        assertTrue(
            "F2: the home follows the target - sidebar when there is a group row",
            grab.contains("groupKey != null -> \"sidebar\"") &&
                grab.contains("else -> \"channel\"")
        )
        assertTrue(
            "F2: and the landing is that group's own requester",
            grab.contains("sidebarRequesters[groupKey]")
        )
        assertTrue(
            "F2: a hidden sidebar or no groups keeps the channel landing",
            grab.contains("channelRequesters[firstRow.channelKey]") &&
                grab.contains("val sidebarTarget = if (!overlayMode && sidebarVisible)")
        )
        assertTrue(
            "F1c: eight frames of awaitFrame + requestFocus, checking the result - the " +
                "list's own entry loop, because the row may still be composing",
            grid.contains("private const val ENTRY_FOCUS_ATTEMPTS = 8") &&
                grab.contains("while (attempts < ENTRY_FOCUS_ATTEMPTS)") &&
                grab.contains("runCatching { requester.requestFocus() }.getOrDefault(false)") &&
                grab.contains("awaitFrame()")
        )
        assertTrue(
            "and the landing is recorded as the grid's focus home, so the next arrow moves",
            grab.contains("focusedRow = if (overlayRow != null) overlayRowIndex else 0") &&
                grab.contains("focusHome = when {") &&
                grab.contains("groupKey != null -> GridFocusHome.SIDEBAR") &&
                grab.contains("else -> GridFocusHome.CHANNEL")
        )
        assertTrue(
            "F1c: one GUIDE line either way - a still-dead entry must be readable in " +
                "COPY DIAGNOSTICS instead of silent",
            grab.contains("\"grid entry-focus landed=\$target attempts=\$attempts \"") &&
                grab.contains("\"grid entry-focus exhausted home=\$home attempts=\$attempts\"")
        )
        assertTrue(
            "F7/Batch F: the landing closes the interactive leg beside the window read, channel-side for the overlay",
            grab.contains("GuideEntryTrace.markFocusLanded(") &&
                !grab.contains("overlayCellId") &&
                grab.contains("groupKey != null -> \"sidebar\"") &&
                grab.contains("else -> \"channel\"")
        )
        assertTrue(
            "Batch F: the overlay lands the playing row's channel column and traces home=channel",
            grab.contains("channel home=channel row=\$overlayRowIndex key=\${overlayRow.channelKey}") &&
                grab.contains("channelRequesters[overlayRow.channelKey]") &&
                grab.contains("focusedCellId = null")
        )
    }

    // ── F2 2026-12-12: the sidebar landing and its fallback ────────────────

    @Test
    fun `a sidebar row that never attaches falls back to the channel column`() {
        assertTrue(
            "F2: an entry still lands when the group row has no requester yet",
            grab.contains("grid entry-focus sidebar row never attached group=\$groupKey") &&
                grab.contains("groupKey = null") &&
                grab.contains("channelRequesters[firstRow.channelKey]")
        )
        assertTrue(
            "F2: and the fallback names itself in the landed line",
            grab.contains("(sidebar fallback)")
        )
        assertTrue(
            "F1c: a focusless entry is still a failure and still says so",
            grab.contains("\"grid entry-focus exhausted home=\$home attempts=\$attempts\"")
        )
    }

    @Test
    fun `a press still wins over the sidebar landing`() {
        assertTrue(
            "F6: viewer input owns the landing - the grab stands down",
            grab.contains("pressOwnsLanding") &&
                grab.contains("grid entry-focus stood-down \$guard") &&
                grab.contains("pressOwnsLanding -> \"viewerPress\"")
        )
    }

    // ── F2b 2026-12-12: every move into the grid collapses the sidebar ──────

    @Test
    fun `every path that puts focus in the grid asks for the collapse`() {
        // The field's first-entry case: RIGHT from All or Recent moved focus into
        // the grid and the sidebar stayed, because the press arrived in the
        // channel column (the entry grab had fallen back there) and only the
        // sidebar row's own arm ever asked for the hide.
        assertTrue(
            "one helper, and it is a no-op once the sidebar is gone",
            grid.contains("fun collapseSidebarForGrid(why: String)") &&
                grid.contains("if (!sidebarVisible) return")
        )
        assertTrue(
            "the sidebar -> grid handoff asks, BEFORE it looks the row up",
            grid.slice("fun enterGrid(rowIndex: Int)", "fun activateCell(")
                .let { it.indexOf("collapseSidebarForGrid(\"sidebar-right\")") in
                    0 until it.indexOf("rows.getOrNull(rowIndex) ?: return") }
        )
        assertTrue(
            "RIGHT out of the channel column asks too - the path the field hit",
            grid.slice("fun onChannelKey(rowIndex: Int, key: Key)", "fun onSidebarKey(")
                .contains("collapseSidebarForGrid(\"channel-right\")")
        )
        assertTrue(
            "and so does any in-grid move",
            grid.slice("fun handoffFocus(", "val requester = if (landing == null)")
                .contains("collapseSidebarForGrid(\"handoff:\$direction\")")
        )
        assertTrue(
            "including the entry grab's own fallback to the channel column",
            grab.contains("collapseSidebarForGrid(\"entry-sidebar-fallback\")")
        )
    }

    // ── T3: the target names the home it lands on ────────────────────────────

    @Test
    fun `the entry target is the first row's channel, sidebar or not`() {
        val channelBranch = grab.slice("var target = ", "var attempts = 0")
        assertTrue(
            "F1b: the first row's channel cell",
            channelBranch.contains("\"channel row=0 key=\${firstRow.channelKey}\"") &&
                grab.contains("channelRequesters[firstRow.channelKey]")
        )
        assertTrue(
            "F2 2026-12-12: the sidebar branch names the group it landed on",
            channelBranch.contains("\"sidebar group=\$groupKey\"")
        )
        assertTrue(
            "F1b: ...and it is the first row of the rows that actually arrived, not " +
                "the row the viewer never had",
            grab.contains("val firstRow = rows.first()") &&
                grab.contains("val requester = requesterFor()")
        )
    }

    // ── T4: the paths that must not be touched ─────────────────────────────

    @Test
    fun `a toggle, a player return and the list keep their own focus paths`() {
        assertFalse(
            "F2a: the toggle re-arms nothing - the screen is already composed there, so " +
                "focus stays on the header and DOWN lands through the header return",
            toggle.contains("gridEntryFocusArmed")
        )
        assertFalse(
            "F2a/F2c: the arming effect is the once-only shape; keying it on the view " +
                "would fire it on every toggle",
            screen.contains("LaunchedEffect(guideView")
        )
        assertTrue(
            "F2c: leaving for a player is marked at the one place every live play goes " +
                "through, and the entry effect consumes it",
            playHandoff.contains("viewModel.noteGuideHandedOffToPlayer()") &&
                arming.contains("val fromPlayback = viewModel.consumeGuidePlaybackReturn()") &&
                arming.contains("&& !fromPlayback")
        )
        assertTrue(
            "F2c: the marker is in memory on an activity-scoped ViewModel, so it survives " +
                "the player without a disk write that a crash could leave set",
            viewModel.contains("private var guideLeftForPlayback = false") &&
                viewModel.contains("internal fun noteGuideHandedOffToPlayer()") &&
                viewModel.contains("internal fun consumeGuidePlaybackReturn(): Boolean")
        )
        assertTrue(
            "F2b: a header return or an in-grid handoff in flight owns focus, and the grab " +
                "stands down for good rather than racing it - F6 adds a viewer press to " +
                "that list, because input wins over a landing",
            grab.contains(
                "if (pendingFocus != null || pendingSidebarFocus || returnFocusSignal > 0 ||"
            ) && grab.contains("pressOwnsLanding")
        )
        assertTrue(
            "F2d: the list's own entry grab is untouched",
            screen.contains("LaunchedEffect(moveFocusToChannelList, groupedChannels)") &&
                screen.contains("while (!focused && attempts < 8)") &&
                screen.contains("channelListFocusRequester.requestFocus()")
        )
        assertFalse(
            "F2d: the phone grid is not wired to this at all",
            grid.contains("GuideGridMobileView") || screen.contains("phoneEntryFocusArmed")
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
