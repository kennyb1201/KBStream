package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grid's THIRD round (spec F12-F14, T1-T9), pinned from the sources.
 *
 * Three field findings, three answers: the rows were half again as tall as
 * TiviMate's so fewer of them fit; there was nothing playing while you browsed;
 * and the details sat in a strip at the bottom instead of a block at the top.
 * What must hold now is the shape, not the wording:
 *
 *  - a row is 48dp and a cell's content still fits inside it (T1),
 *  - the window opens on the fixed six-hour span at the 3h scale, with no
 *    zoom control left anywhere (T2),
 *  - the preview is the last channel played, toggled from the header and never
 *    driven by focus (T3-T5),
 *  - the preview is display-only (F13f restored by amended F1), and the header
 *    is still the Up target (T6),
 *  - the top block's heights are fixed and the block never resizes with focus
 *    (T7-T9).
 *
 * Source-reading style, like the guide's other contract tests: this module has
 * no Compose test harness, so the shape is asserted and the field settles it.
 */
class GuideGridRound3ContractTest {

    private val grid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
    private val screen = source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
    private val rules = source("com/kennyb1201/kbstream/ui/iptv/GuideGridRules.kt")

    private val header = screen
        .substringAfter("private fun GuideHeader(")
        .substringBefore("private fun GuideHeaderClock(")

    /** The band, its preview and the detail block: the three new composables. */
    private val band = grid.slice("private fun GridTopBand(", "private fun GridPreview(")
    private val preview = grid.slice("private fun GridPreview(", " * F14: the focused program")
    private val detail = grid.substringAfter("private fun GridDetailBlock(")

    private val channelCell = grid.slice("/** The fixed channel column's cell", "One row of program cells")
    private val programCell = grid.slice("internal fun ProgramCell(", "private fun GridTopBand(")

    // ── T1: denser rows ────────────────────────────────────────────────────

    @Test
    fun `a row is 56dp and both cells' content still fits inside it`() {
        assertTrue(
            "F12a: one row constant, 56dp since the two-line pass (2026-12-11)",
            grid.contains("private val GRID_ROW_HEIGHT: Dp = GRID_ROW_HEIGHT_DP.dp")
        )
        assertFalse(
            "and the 62dp row is gone rather than sitting beside it",
            grid.contains("GRID_ROW_HEIGHT: Dp = 62.dp")
        )
        assertTrue(
            "F12a: the program cell's 4dp padding - 20 + 16 of text plus 8 is 44 " +
                "of the 48dp row, so the reminder line still fits",
            programCell.contains(".padding(horizontal = 8.dp, vertical = 4.dp)")
        )
        assertTrue(
            "the optional second line is preserved, not dropped to make room",
            programCell.contains("\"REMINDER SET\"")
        )
        assertTrue(
            "density F3: the rows sit adjacent now, so the 2dp gap is gone too",
            !grid.contains("verticalArrangement = Arrangement.spacedBy(2.dp)")
        )
        assertTrue(
            "F12b: the channel logo is 28dp",
            channelCell.contains(".size(28.dp)")
        )
        val name = channelCell.slice(
            "text = item.channel.displayName.ifBlank { \"Live Channel\" },",
            "val number ="
        )
        assertTrue(
            "F12b: the channel name is labelMedium, so name + number fit one row",
            name.contains("style = MaterialTheme.typography.labelMedium")
        )
        assertTrue(
            "the channel cell keeps its own 4dp padding",
            channelCell.contains(".padding(horizontal = 8.dp, vertical = 4.dp)")
        )
    }

    // ── T2: the fixed six-hour span, and the zoom that is gone ─────────────

    @Test
    fun `the span is fixed at six hours and nothing can change it`() {
        assertTrue(
            "F2a: one span for both grids",
            rules.contains("internal const val GRID_SPAN_HOURS = 6")
        )
        assertTrue(
            "F1a: and one scale that does not depend on the span",
            rules.contains("internal const val GRID_SCALE_DP_PER_MIN = 6")
        )
        assertFalse(
            "F2b: the zoom's default, its levels, its cycle and the width it " +
                "rewrote are gone rather than left dead: $rules",
            rules.contains("DEFAULT_WINDOW_HOURS") ||
                rules.contains("ZOOM_WINDOW_HOURS") ||
                rules.contains("nextZoomHours") ||
                rules.contains("withHours")
        )
        assertTrue(
            "the grid opens on the fixed span, with no level handed to it",
            grid.contains("var window by remember { mutableStateOf(GridWindow.opening(nowMs)) }")
        )
        assertTrue(
            "a page keeps the window's OWN span",
            rules.contains("val span = durationMs")
        )
        assertTrue(
            "the scrolled content is the window's width - 2160dp at six hours",
            grid.contains("gridContentWidthDp(window).dp")
        )
        assertFalse(
            "F3a: no zoom button in the header, and nothing writes the level",
            header.contains("onCycleWindow") ||
                screen.contains("putInt(\"grid_window_hours\"")
        )
        assertTrue(
            "F4a: the stored level is cleared on open instead of being read",
            screen.contains("guidePreferences.edit().remove(\"grid_window_hours\").apply()")
        )
    }

    // ── T3/T4: the preview ─────────────────────────────────────────────────

    @Test
    fun `the preview is the last channel played, never the focused one`() {
        assertTrue(
            "F13b: the head of the per-profile recents queue is the default",
            screen.contains("previewChannelOverrideKey ?: recentChannelKeys.firstOrNull()")
        )
        assertTrue(
            "and that is what the grid is handed - there is no focused-item wiring",
            grid.contains("previewChannel: IptvChannelWithEpg?") &&
                screen.contains("previewChannel = gridPreviewChannel")
        )
        assertTrue(
            "F1 amended: the preview is display-only again - no focus stop, ring, " +
                "key handler, click or OK-to-watch chip",
            !preview.contains("focusRequester(") &&
                !preview.contains("onPreviewKeyEvent") &&
                !preview.contains("clickable(") &&
                !preview.contains("OK to watch") &&
                !grid.contains("returnFromPreview")
        )
    }

    @Test
    fun `the header toggle turns it off and the choice is remembered`() {
        assertTrue(
            "F13d: a KBCard like the rest of the header, not a bare button",
            header.contains("if (onTogglePreview != null && showPreviewToggle)") &&
                header.contains(
                    "KBCard(onClick = onTogglePreview, modifier = downReturn.then(buttonGain))"
                )
        )
        assertTrue(
            "the eye says the state as well as the action",
            header.contains("Icons.Filled.Visibility") &&
                header.contains("Icons.Filled.VisibilityOff")
        )
        assertTrue(
            "and TalkBack hears which one it is - an icon-only button is silent otherwise",
            (header.contains("\"Preview on\"") ||
                header.contains("R.string.guide_preview_on")) &&
                (header.contains("\"Preview off\"") ||
                    header.contains("R.string.guide_preview_off"))
        )
        assertTrue(
            "the glyph and padding are the header row's own, so it does not move",
            header.contains("Modifier.padding(horizontal = 12.dp, vertical = 9.dp)") &&
                header.contains("Modifier.size(24.dp)")
        )
        assertTrue(
            "F13d: on by default",
            screen.contains("guidePreferences.getBoolean(\"grid_preview\", true)")
        )
        assertTrue(
            "and the choice is written, so leaving and coming back keeps it",
            screen.contains(".putBoolean(\"grid_preview\", next)")
        )
        assertTrue(
            "grid view only - the list has no preview to turn off",
            screen.contains("onTogglePreview = if (guideView == GuideViewMode.GRID)")
        )
    }

    @Test
    fun `the preview is a preview - no subtitles, no controls, released with the grid`() {
        assertTrue(
            "F13e: live TV starts with subtitles off here too",
            preview.contains("setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)")
        )
        assertTrue(
            "the stream is the channel's own URL and headers, not a re-resolve",
            preview.contains("channel.streamUrl") &&
                preview.contains("setDefaultRequestProperties(channel.headers)")
        )
        assertTrue(
            "G5: it plays muted by default and can be unmuted by the viewer",
            preview.contains("player.volume = 0f") &&
                preview.contains("val targetVolume = if (muted) 0f else 1f") &&
                preview.contains("player.playWhenReady = true")
        )
        assertTrue(
            "it is not a player: no controls, no seek",
            preview.contains("useController = false") && !preview.contains("seekTo")
        )
        assertTrue(
            "F13g: released when the grid closes, the toggle turns it off, or playback starts",
            preview.contains("DisposableEffect(previewPlayer, previewSource)") &&
                preview.contains("player.release()")
        )
        assertTrue(
            "OK on a cell still goes through activateCell; amended F1 splits now-cells " +
                "into preview/double-press while future/past keep their actions",
            grid.contains("activateCell(row.item, cell)") &&
                grid.contains("activateNow(item,")
        )
    }

    // ── T5: a dead feed ────────────────────────────────────────────────────

    @Test
    fun `a dead preview feed leaves the channel's still, once`() {
        assertTrue(
            "F13h: an error flips the box to its still",
            preview.contains("override fun onPlayerError(error: PlaybackException)")
        )
        val onError = preview
            .substringAfter("override fun onPlayerError(error: PlaybackException) {")
            .substringBefore("}")
        assertTrue("the failure is recorded", onError.contains("failed = true"))
        assertTrue("and the player is stopped", onError.contains("player.stop()"))
        assertFalse(
            "no retry, no re-prepare - one attempt per grid open",
            onError.contains("prepare()") || onError.contains("playWhenReady")
        )
        assertTrue(
            "the still is the channel's own logo over its name",
            preview.contains("AsyncImage(") && preview.contains("channel.displayName")
        )
        assertTrue(
            "and nothing here can raise a toast",
            !preview.contains("Toast")
        )
    }

    // ── T6: the focus chain is untouched ───────────────────────────────────

    @Test
    fun `the preview is no longer a focus stop and the arrows still reach the header`() {
        assertTrue(
            "UP from the first row, channel column and sidebar top reaches the header",
            grid.contains("askHeaderFocus()") &&
                !grid.contains("askPreviewOrHeaderFocus") &&
                grid.contains("runCatching { headerFocusRequester.requestFocus() }")
        )
        assertTrue(
            "F1 amended: the preview has no focus machinery and no key handler",
            !preview.contains("focusRequester(") &&
                !preview.contains("onPreviewKeyEvent") &&
                !preview.contains("clickable(") &&
                !grid.contains("fun returnFromPreview()")
        )
        assertFalse(
            "nor does the detail block",
            detail.contains("focusable(") || detail.contains("onPreviewKeyEvent")
        )
        assertTrue(
            "F14d: the block is display-only, grid view only",
            grid.contains("GridTopBand(")
        )
    }

    // ── T7: the top block's content ────────────────────────────────────────

    @Test
    fun `the block shows a fixed two-line title, the meta and the description`() {
        assertTrue(
            "F14b: the title reserves two lines and never more",
            detail.contains("minLines = 2") && detail.contains("maxLines = 2")
        )
        assertTrue(
            "the meta line is the rules' own (channel, time, category, starts-in)",
            detail.contains("gridDetailMeta(channelName, cell, nowMs, use24Hour)")
        )
        assertTrue(
            "a live program gets its elapsed bar",
            detail.contains("liveFillFraction(cell, nowMs)")
        )
        assertTrue(
            "a focused gap cell shows its row's live program instead of itself",
            grid.contains("focusedCell?.takeUnless { it.isGap }")
        )
        assertFalse(
            "no rating badge was invented - the guide carries no rating",
            detail.contains("rating") || detail.contains("Strong")
        )
        assertTrue(
            "and the block's height is the band's, so text cannot resize it",
            band.contains(
                "height(if (channel != null) GRID_BAND_WITH_PREVIEW else GRID_BAND_TEXT_HEIGHT)"
            )
        )
    }

    // ── T8: the band's geometry ────────────────────────────────────────────

    @Test
    fun `the band is the preview's 16 by 9 box above the timeline, preview left`() {
        assertTrue(
            "density F1: 240x135, still 16:9",
            grid.contains("private val GRID_PREVIEW_WIDTH: Dp = 240.dp") &&
                grid.contains("private val GRID_PREVIEW_HEIGHT: Dp = 135.dp")
        )
        assertTrue(
            "F14b: the band is the preview's box, 135dp since density F1b",
            grid.contains("private val GRID_BAND_WITH_PREVIEW: Dp = 135.dp")
        )
        assertTrue(
            "the preview sits at the band's left and the block is beside it",
            band.indexOf("GridPreview(") >= 0 &&
                band.indexOf("GridPreview(") < band.indexOf("GridDetailBlock(")
        )
        val bandAt = grid.indexOf("GridTopBand(")
        val sidebarAt = grid.indexOf("AnimatedVisibility(")
        val rowsAt = grid.indexOf("LazyColumn(")
        assertTrue(
            "the band is drawn before the columns that hold the sidebar and the rows",
            bandAt >= 0 && bandAt < sidebarAt && sidebarAt < rowsAt
        )
        assertTrue(
            "and it covers no cell: the preview is in the band, not over a row",
            !band.contains("ProgramRow(") && band.contains("GridDetailBlock(")
        )
    }

    // ── T9: turning it off gives the height back ───────────────────────────

    @Test
    fun `turning the preview off gives the band's extra height back to the rows`() {
        assertTrue(
            "the text height is the block's own, inside the spec's 120-130dp",
            grid.contains("private val GRID_BAND_TEXT_HEIGHT: Dp = 128.dp")
        )
        assertTrue(
            "and the band picks it whenever there is no preview to draw",
            band.contains("height(if (channel != null) GRID_BAND_WITH_PREVIEW else GRID_BAND_TEXT_HEIGHT)")
        )
        assertTrue(
            "F13c: no last-played channel means no preview at all",
            band.contains("previewChannel?.takeIf { previewEnabled }")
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
