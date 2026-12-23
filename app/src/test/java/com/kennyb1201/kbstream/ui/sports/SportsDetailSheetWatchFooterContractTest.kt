package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The game sheet's three-part split, and the field fault it fixes.
 *
 * Reported 2026-10-10: on the game detail sheet the WATCH button and the backup
 * channel rows were neither visible nor reachable. They were the last rows of
 * the sheet's scrolling body, under the pinned header AND a pinned stats block;
 * with a full stats section (win probability, team comparison, last play) the
 * pinned part consumed the sheet and the `weight(1f)` body was left with no
 * visible room, so its rows were laid out only in the sense that they existed.
 *
 * The fix, and what is pinned here: the sheet is a pinned header, a scrolling
 * middle (stats at the top, then the venue rows, the leaders and the backups),
 * and a pinned footer holding the one action. Two things follow, and both are
 * asserted rather than assumed. WATCH is not a descendant of the scrolling body
 * at all, so it is always laid out. And because focusing WATCH on open was what
 * used to scroll the body, a WATCH outside that body cannot scroll it - which is
 * also why the stats, now the top of the scroll, stay where they are drawn.
 *
 * There is no TV and no Compose UI-test harness in CI, so the sheet's tree is
 * read out of the source, as the hub's other contracts are: the STRUCTURE is
 * what is pinned here (which composable is a child of which), never a rendered
 * pixel.
 */
class SportsDetailSheetWatchFooterContractTest {

    private val hub: String by lazy { source(HUB).replace(Regex("\\s+"), " ") }

    /**
     * The whole game sheet, including the helpers it calls.
     *
     * Ends at the NEXT composable, not at `DetailRow`: the team-schedule sheet
     * (spec audit 2026-11-18, Sports M2) was added between them, and a slice that
     * spanned it read its footer's `weight(1f)` and its own focus request as if
     * they belonged to this sheet.
     */
    private val sheet: String by lazy {
        slice("private fun GameDetailSheet(", "private fun TeamScheduleSheet(")
    }

    /** The sheet function alone, ending where the next sheet begins. */
    private val sheetCall: String by lazy {
        slice("private fun GameDetailSheet(", "private fun TeamScheduleSheet(")
    }

    /** The scrolling middle, ending where the stats block it heads begins. */
    private val body: String by lazy {
        slice("private fun ColumnScope.DetailSheetBody(", "private fun StatsSection(")
    }

    @Test
    fun `WATCH is the pinned footer, not a row inside the scrolling body`() {
        assertTrue(
            "the body is called from the sheet - and the action is drawn after it, so the split reads " +
                "in one place",
            sheetCall.contains("DetailSheetBody(") &&
                sheetCall.indexOf("DetailSheetBody(") < sheetCall.indexOf(".focusRequester(watchButton)")
        )
        assertFalse(
            "the action must not be a descendant of the scrolling middle, or a full stats block can " +
                "push it into a region the body has no room for",
            body.contains("watchButton")
        )
        assertFalse(
            "the scroll lives in the helper, so nothing in the sheet function - the footer included - " +
                "is inside it",
            sheetCall.contains("verticalScroll")
        )
        val footer = sheetCall.substring(sheetCall.indexOf("if (channel != null && SportsDetailRules.watchOffered(game)) {"))
        assertFalse(
            "and the footer wraps its content: no weight, which would let it claim scrollable space",
            footer.contains("weight(")
        )
        assertTrue(
            "the stats move with the body, as its first child",
            body.contains("StatsSection(") &&
                body.indexOf("StatsSection(") <
                body.indexOf("SportsDetailRules.detailRows(game).forEach")
        )
    }

    @Test
    fun `the footer still plays the whole ordered list and still focuses itself on open`() {
        assertTrue(
            "enabled, the footer plays `channels` head-first, exactly as the body row did",
            sheetCall.contains("onClick = { onPlay(channels) }") &&
                sheetCall.contains("SportsDetailRules.watchLabel(")
        )
        assertTrue(
            "and it is focused on open, so one press watches - confirmed rather than assumed, since " +
                "the pinned footer only composes a frame after the sheet opens",
            sheetCall.contains(".focusRequester(watchButton)") &&
                sheetCall.contains("watchButton.requestFocus()") &&
                sheetCall.contains("while (!landed && attempts < HUB_ENTRY_FOCUS_ATTEMPTS) {")
        )
        // Two mutually exclusive branches: the action's when there is a channel,
        // and CLOSE's when there is not. The no-channel branch used to ask the
        // invisible anchor for focus, which is not focusable at all, so the sheet
        // opened with focus nowhere and the D-pad read as dead until Back (m12).
        // Both requests are outside the scroll.
        assertTrue(
            "both branches claim focus, and neither request lives in the scroll",
            sheetCall.contains("landed = runCatching { watchButton.requestFocus() }") &&
                sheetCall.contains("landed = runCatching { closeButton.requestFocus() }") &&
                !body.contains("requestFocus")
        )
        assertEquals(
            "exactly two focus requests in the whole sheet - one per branch: the action's, and" +
                " CLOSE's (the anchor's is gone, not added to)",
            2,
            Regex("requestFocus\\(\\)").findAll(sheet).count()
        )
        assertFalse(
            "the shared scroll body asks for no focus of its own, so opening the sheet moves nothing",
            slice("private fun ColumnScope.SheetScrollBody(", "private fun Modifier.focusDownTo(")
                .contains("requestFocus")
        )
    }

    @Test
    fun `a full stats section and backups leave the footer laid out below them`() {
        assertTrue(
            "the stats are gated on having something to draw",
            body.contains("summary?.takeIf { SportsDetailRules.hasStats(it) }?.let { stats ->")
        )
        assertTrue(
            "and they are the matched list minus its head: the head is what the footer plays, so a " +
                "correction that leads the list leaves the other feeds here as the backups",
            body.contains("val backups = channels.drop(1)")
        )
        assertTrue(
            "the backup feeds stay in the scrolling middle, under that stats block",
            body.contains("if (backups.isNotEmpty()) {") &&
                body.indexOf("StatsSection(") <
                body.indexOf("if (backups.isNotEmpty()) {") &&
                body.contains("BackupChannelLabel(channel = backup)")
        )
        assertTrue(
            "and the footer sits after both of them in the sheet's own order, so nothing the body draws " +
                "can come between it and the plate's bottom edge",
            sheetCall.contains(".padding(top = 10.dp)") &&
                sheetCall.indexOf("DetailSheetBody(") < sheetCall.indexOf(".padding(top = 10.dp)")
        )
    }

    @Test
    fun `the D-pad walks the body top to bottom, then hands off to the action`() {
        assertTrue(
            "the pills chain downward in the order they are drawn, ending with the platform's own search",
            body.contains("backups.forEachIndexed { index, backup ->") &&
                body.contains(
                    ".focusRequester(backupButtons[index]) " +
                        ".focusDownTo(backupButtons.getOrNull(index + 1) ?: reminderFocus)"
                )
        )
        assertTrue(
            "and the action below them names the LAST pill - or, with no pills, the LAST stat row - " +
                "as the stop above it",
            sheetCall.contains(
                ".focusUpTo( if (reminderActionable && game.state == GameState.UPCOMING) " +
                    "reminderFocus else backupButtons.lastOrNull() ?: statRows.lastOrNull() " +
                    "?: seasonButtons.lastOrNull() )"
            )
        )
        assertTrue(
            "the one requester per pill is still made from the same list the body draws",
            sheetCall.contains(
                "val backupButtons = remember(backups.size) { List(backups.size) { FocusRequester() } }"
            )
        )
    }

    @Test
    fun `with no matched channel the footer is still honest and never a D-pad stop`() {
        assertTrue(
            "the enabled branch exists only behind a matched channel",
            sheetCall.contains("if (channel != null && SportsDetailRules.watchOffered(game)) {")
        )
        assertTrue(
            "and the disabled one keeps the rules' own honest label",
            sheetCall.contains("SportsDetailRules.watchLabel(false, lineupMissing, matchingDone)")
        )
        assertTrue(
            "which is a plain Surface, so it is not focusable and cannot be a D-pad stop",
            sheetCall.contains("Surface(") && sheetCall.contains("enabled = false")
        )
        val enabled = sheetCall.substring(
            sheetCall.indexOf("if (channel != null && SportsDetailRules.watchOffered(game)) {"),
            sheetCall.indexOf("} else {")
        )
        val disabled = sheetCall.substring(sheetCall.indexOf("} else {"))
        assertTrue(
            "only the matched branch carries the WATCH requester - the no-channel branch focuses its" +
                " own visible CLOSE instead, because the anchor it used to point at takes no focus",
            enabled.contains(".focusRequester(watchButton)") &&
                !disabled.contains("focusRequester(watchButton)") &&
                disabled.contains(".focusRequester(closeButton)")
        )
    }

    @Test
    fun `the top of the body is a D-pad stop, and the first pill hands Up to the last stat row`() {
        // Reported 2026-10-10, on top of the split above: "i cant scroll up all
        // the way to see the stats it stops at the first backup channel." The
        // stats, the venue rows and the leaders are Text and take no focus, so
        // the pills were the topmost stop in this scroll and Up from the first
        // one had no stop to move to - focus stayed put and the scroll with it.
        // The anchor is that missing stop. It is 1dp, draws nothing and answers
        // no press, so the focus the viewer sees never changes; all it does is
        // put a focus node at the top of the body, which focusing it scrolls to.
        assertTrue(
            "the sheet declares the anchor beside the pill requesters - one sheet, one anchor",
            sheetCall.contains("val topAnchor = remember { FocusRequester() }") &&
                sheetCall.contains("topAnchor = topAnchor,")
        )
        assertTrue(
            "the body draws it, and before everything else: only the FIRST row of the scroll " +
                "puts the scroll at the top",
            body.contains("focusRequester(topAnchor)") &&
                body.indexOf("focusRequester(topAnchor)") <
                body.indexOf("summary?.takeIf { SportsDetailRules.hasStats(it) }?.let { stats ->")
        )
        val anchor =
            "Box( modifier = Modifier .size(1.dp) .focusRequester(topAnchor) " +
                ".focusDownTo(statRows.firstOrNull() ?: backupButtons.firstOrNull()) " +
                ".focusProperties { canFocus = true } .focusable() .focusUpTo(headerFocus) )"
        assertTrue(
            "the anchor is a real focus TARGET - an invisible 1dp box with a requester, no press " +
                "handling, and its own Down to the first stat row (the first pill when there are none)",
            body.contains(anchor)
        )
        assertTrue(
            "it is not a control: nothing happens when it is pressed, so it must not be a clickable",
            !anchor.contains("onClick") && !anchor.contains("clickable")
        )
        val firstPill = body.substring(body.indexOf("backups.forEachIndexed { index, backup ->"))
        assertTrue(
            "and exactly the first pill names the LAST stat row as the stop above it - the rest keep " +
                "the platform's own Up, which already walked the pills",
            firstPill.contains(
                "if (index == 0) Modifier.focusUpTo(statRows.lastOrNull() ?: topAnchor) else Modifier"
            ) &&
                1 == Regex("focusUpTo\\(statRows.lastOrNull\\(\\) \\?: topAnchor\\)")
                    .findAll(body).count()
        )
        assertTrue(
            "the anchor's own requester is the sheet's, so focusing it from the pill scrolls THIS " +
                "body rather than a requester with nothing attached",
            body.contains(".focusRequester(topAnchor)") &&
                !body.contains(".focusRequester(remember")
        )
    }

    private fun slice(startMarker: String, endMarker: String): String {
        val start = hub.indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = hub.indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return hub.substring(start, end)
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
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

    private companion object {
        const val HUB = "com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt"
    }
}
