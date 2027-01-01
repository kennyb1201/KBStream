package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Amended F1 (2026-12-16): single OK previews, double OK opens full screen.
 *
 * Pins the display-only preview (F13f restored), the immediate single-press
 * preview tune with a 450ms double window, key-repeat filtering, the separate
 * preview channel selection (no recents writes), the preview hint, per-channel
 * headers/one-player retune, and the preview-off/overlay branch.
 */
class GuideSingleDoubleOkContractTest {

    private val grid by lazy { source(GRID) }
    private val screen by lazy { source(SCREEN) }
    private val preview by lazy {
        between(grid, "private fun GridPreview(", "@Composable\nprivate fun GridDetailBlock(")
    }
    private val detail by lazy { grid.substringAfter("private fun GridDetailBlock(") }
    private val activateNow by lazy { between(grid, "fun activateNow(", "fun activateCell(") }
    private val activateCell by lazy { between(grid, "fun activateCell(", "fun activateChannel(") }

    @Test
    fun `the preview is display-only and Up from the grid reaches the header`() {
        assertFalse(
            "no focus stop, ring, key handler or click on the preview",
            preview.contains("focusRequester(") ||
                preview.contains("onFocusChanged") ||
                preview.contains("onPreviewKeyEvent") ||
                preview.contains("clickable(")
        )
        assertFalse("no old OK-to-watch chip", preview.contains("OK to watch"))
        assertFalse("the focusable-preview helper is gone", grid.contains("askPreviewOrHeaderFocus"))
        assertFalse("the return-from-preview helper is gone", grid.contains("returnFromPreview"))
        val cellKey = between(grid, "fun onCellKey(", "fun onChannelKey(")
        val channelKey = between(grid, "fun onChannelKey(", "fun onSidebarKey(")
        val sidebarKey = between(grid, "fun onSidebarKey(", "val focusedCell")
        assertTrue(
            "grid top, channel column and sidebar top all ask the header directly",
            cellKey.contains("askHeaderFocus()") &&
                channelKey.contains("askHeaderFocus()") &&
                sidebarKey.contains("askHeaderFocus()")
        )
    }

    @Test
    fun `single OK previews immediately and double OK opens full screen`() {
        assertTrue(
            "single is immediate: no delay/timer before the first preview tune",
            !activateNow.contains("delay(") && activateNow.contains("onPreviewChannel(item)")
        )
        assertTrue(
            "a double escalates through the exact onPlay path",
            activateNow.contains("isDoublePress(targetKey, now)") &&
                activateNow.contains("onPlay(item)")
        )
        assertTrue(
            "double timing is the shared 450ms tracker keyed on the cell/channel target",
            activateCell.contains("activateNow(item, \"cell:${'$'}{gridChannelKey(item)}:${'$'}{cell.id}\")") &&
                grid.contains("fun activateChannel(item: IptvChannelWithEpg)") &&
                grid.contains("activateNow(item, \"channel:${'$'}{gridChannelKey(item)}\")")
        )
        assertTrue(
            "the tracker is remembered and reset when the preview is turned off",
            grid.contains("val previewPressTracker = remember { GuideOkPressTracker() }") &&
                grid.contains("if (!previewEnabled) previewPressTracker.reset()")
        )
        assertTrue(
            "the clock is the monotonic Android uptime clock",
            grid.contains("SystemClock.uptimeMillis()") &&
                source("com/kennyb1201/kbstream/ui/iptv/GuideOkPressTracker.kt")
                    .contains("GUIDE_DOUBLE_OK_WINDOW_MS = 450L")
        )
    }

    @Test
    fun `holding OK ignores key repeats so it cannot double-fire`() {
        val repeats = Regex("event\\.nativeKeyEvent\\.repeatCount").findAll(grid).count()
        assertTrue(
            "cell, channel and sidebar wrappers ignore key repeats",
            repeats >= 3 && grid.contains("repeatCount > 0") && grid.contains("repeats > 0")
        )
        listOf(
            "onKey(event.key)",
            "onKey(rowIndex, event.key)",
            "onKey(index, event.key)"
        ).forEach { call ->
            val at = grid.indexOf(call)
            assertTrue("missing handler: $call", at >= 0)
            val handler = grid.substring(0, at).substringAfterLast(".onPreviewKeyEvent { event ->")
            assertTrue(
                "repeat activation is consumed before the handler: $call",
                handler.contains("isGuideActivateKey(event.key)") &&
                    handler.contains("return@onPreviewKeyEvent true")
            )
        }
    }

    @Test
    fun `same channel is a no-op but still arms the double window`() {
        val branch = activateNow.substringAfter("if (previewPressTracker.isDoublePress(targetKey, now))")
            .substringAfter("} else {")
        assertTrue(
            "the single branch still calls onPreviewChannel after the tracker recorded the press",
            branch.contains("onPreviewChannel(item)")
        )
        val previewTune = screen
            .substringAfter("onPreviewChannel = { item ->")
            .substringBefore("playerActive = playerActive,")
        assertTrue(
            "GuideScreen keeps the preview channel in session state only when it changes",
            previewTune.contains("val key = channelKey(item)") &&
                previewTune.contains("if (key != gridPreviewChannel?.let(::channelKey))") &&
                previewTune.contains("previewChannelOverrideKey = key")
        )
        assertFalse(
            "a preview tune writes no recents, selection or remembered guide position",
            previewTune.contains("recentChannelKeys =") ||
                previewTune.contains("selectedChannelId =") ||
                previewTune.contains("rememberGuidePosition(")
        )
    }

    @Test
    fun `explicit preview selection overrides last watched for the session and resets on re-entry`() {
        assertTrue(
            "session state is keyed on profile and overlay mode",
            screen.contains("var previewChannelOverrideKey by remember(activeProfileId, overlayMode)")
        )
        assertTrue(
            "override wins, otherwise last-watched recents is the default",
            screen.contains(
                "val key = previewChannelOverrideKey ?: recentChannelKeys.firstOrNull()\n" +
                    "            ?: return@remember null"
            )
        )
        assertTrue(
            "full-screen play and playerActive clear the override",
            screen.contains("if (playerActive) previewChannelOverrideKey = null") &&
                screen.substringAfter("onPlay = { item ->")
                    .substringBefore("selectedChannelId = item.channel.id")
                    .contains("previewChannelOverrideKey = null")
        )
        assertTrue(
            "an explicit tune creates the preview even when nothing was watched yet: the " +
                "preview-on branch does not look at previewChannel",
            !activateNow.contains("previewChannel")
        )
        assertFalse(
            "dead-preview state does not block double-press full screen",
            activateNow.contains("failed")
        )
    }

    @Test
    fun `preview off and overlay mode open full screen immediately with no double window`() {
        assertTrue(
            "preview off returns to onPlay before the tracker",
            activateNow.contains(
                "if (!previewEnabled) {\n            onPlay(item)\n            return\n        }"
            )
        )
        assertTrue(
            "overlay forces preview off so its single OK keeps the F3 tune-and-close branch",
            screen.contains("previewEnabled = gridPreviewEnabled && !overlayMode")
        )
        assertTrue(
            "channel column OK uses the same branch",
            between(grid, "fun onChannelKey(", "fun onSidebarKey(")
                .contains("rows.getOrNull(rowIndex)?.let { activateChannel(it.item) }")
        )
    }

    @Test
    fun `future past and gap cells keep their existing actions`() {
        assertTrue("gap does nothing", activateCell.contains("if (cell.isGap) return"))
        assertTrue(
            "future still toggles reminders on every press",
            activateCell.contains("cell.startUtcMillis > nowMs -> onToggleReminder(item, cell)")
        )
        assertTrue(
            "past still launches catch-up",
            activateCell.contains("else -> onCatchup?.invoke(item, cell)")
        )
        val futureAndPast = activateCell
            .substringAfter("when {")
            .substringBefore("nowMs < cell.endUtcMillis")
            .plus(activateCell.substringAfter("else -> onCatchup?.invoke(item, cell)"))
        assertFalse(
            "neither future nor past enters the preview/double-press path",
            futureAndPast.contains("activateNow") || futureAndPast.contains("previewPressTracker")
        )
    }

    @Test
    fun `the preview hint shows only when preview is on and is not focusable`() {
        assertTrue(
            "band passes previewEnabled as the hint flag",
            between(grid, "private fun GridTopBand(", "private fun GridPreview(")
                .contains("showPreviewHint = previewEnabled")
        )
        assertTrue(
            "exact hint copy, conditional on preview on",
            detail.contains("if (showPreviewHint)") &&
                detail.contains("R.string.guide_ok_preview_ok_ok_watch")
        )
        val hint = detail.substringAfter("if (showPreviewHint)")
        assertFalse("the hint is a plain non-focusable Text", hint.contains("focusable("))
        assertTrue(
            "preview on is the toggle, not the presence of a channel",
            between(grid, "private fun GridTopBand(", "private fun GridPreview(")
                .contains("previewChannel?.takeIf { previewEnabled }")
        )
    }

    @Test
    fun `preview retune keys headers per channel and keeps one player at a time`() {
        assertTrue(
            "player and failure state are keyed on channel id, URL, headers and explicit tune",
            preview.contains("remember(channel.id, channel.streamUrl, channel.headers)") &&
                preview.contains("var failed by remember(previewSource, explicit)") &&
                preview.contains("val previewPlayer = remember(previewSource, explicit, playerActive)")
        )
        assertTrue(
            "headers are applied to the factory every time a player is built",
            preview.contains("setDefaultRequestProperties(channel.headers)")
        )
        assertTrue(
            "changing source disposes/stops/releases the old player before the new effect prepares",
            preview.contains("DisposableEffect(previewPlayer, previewSource)") &&
                preview.contains("player.stop()") &&
                preview.contains("player.release()")
        )
        assertTrue(
            "the PlayerView is keyed on the player so a retune attaches the new one",
            preview.contains("key(attachedPlayer)") &&
                preview.contains("player = attachedPlayer")
        )
        val prepareCalls = Regex("player\\.prepare\\(\\)").findAll(preview).count()
        assertTrue("one prepare per tune, no retry loop", prepareCalls == 1)
        assertTrue(
            "one player factory per source",
            Regex("ExoPlayer\\.Builder\\(").findAll(preview).count() == 1
        )
    }

    private fun between(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("marker missing: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        assertTrue("marker missing after $start: $end", to > from)
        return text.substring(from, to)
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val GRID = "com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt"
        const val SCREEN = "com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt"
    }
}
