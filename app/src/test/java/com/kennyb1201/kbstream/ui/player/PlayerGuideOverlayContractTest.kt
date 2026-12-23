package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F3 (2026-12-16): the in-player guide is the full guide composable in a
 * transparent ComposeView overlay, not the old 420dp side panel.
 *
 * Pins the host, the lazy activity-scoped ViewModel, the entry gate and keys,
 * tune-and-close, Back, the overlay-mode switches, and the deletion of the old
 * panel and its separate EPG read path.
 */
class PlayerGuideOverlayContractTest {

    private val activity: String by lazy {
        source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
    }
    private val screen: String by lazy {
        source("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
    }
    private val grid: String by lazy {
        source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
    }
    private val layout: String by lazy {
        resource("layout/activity_player.xml")
    }

    @Test
    fun `the player hosts the full guide in a ComposeView and the old panel is gone`() {
        assertTrue(
            "the overlay host is a ComposeView in the player layout",
            layout.contains("androidx.compose.ui.platform.ComposeView") &&
                layout.contains("@+id/guide_overlay_host")
        )
        assertFalse(
            "the old 420dp side panel container is deleted",
            layout.contains("channel_guide_container")
        )
        assertFalse(
            "the old adapter is deleted",
            File(mainRoot(), "java/com/kennyb1201/kbstream/ui/player/ChannelGuideAdapter.kt").exists()
        )
        assertFalse(
            "the old now/next read path is deleted",
            File(mainRoot(), "java/com/kennyb1201/kbstream/ui/player/ChannelGuidePrograms.kt").exists()
        )
        assertFalse(
            "the old row layout is deleted",
            File(mainRoot(), "res/layout/channel_guide_item.xml").exists()
        )
        assertFalse(
            "the old row publisher is gone",
            activity.contains("publishChannelGuideRows")
        )
        assertFalse(
            "the old program loader is gone",
            activity.contains("loadChannelGuidePrograms")
        )
        assertFalse(
            "the old import watcher is gone",
            activity.contains("channelGuideWatchJob")
        )
        assertFalse(
            "the old LEFT/RIGHT group switch is gone",
            activity.contains("switchChannelGuideGroup")
        )
        assertTrue(
            "the zap banner's shared guide-id resolution stays",
            activity.contains("private fun guideChannelIdFor(") &&
                activity.contains("private suspend fun resolveMissingGuideMatches(")
        )
    }

    @Test
    fun `the overlay uses an activity-scoped lazy ViewModel and overlayMode`() {
        assertTrue(
            "the ViewModel is created on first guide open, not on player start",
            activity.contains("private val iptvViewModel: IptvViewModel by viewModels()")
        )
        assertTrue(
            "the host composes GuideScreen in overlay mode",
            activity.contains("GuideScreen(") &&
                activity.contains("overlayMode = true") &&
                activity.contains("overlayPlayingChannelKey = guideOverlayPlayingKey.value")
        )
        assertTrue(
            "the Compose content is set once and visibility is driven by state",
            activity.contains("guideOverlayContentSet") &&
                activity.contains("guideOverlayVisible.value")
        )
        assertTrue(
            "GuideScreen exposes the overlay flag and playing-channel key",
            screen.contains("overlayMode: Boolean = false") &&
                screen.contains("overlayPlayingChannelKey: String? = null")
        )
        assertTrue(
            "the grid receives the overlay entry landing key",
            grid.contains("overlayMode: Boolean = false") &&
                grid.contains("overlayLandingChannelKey: String? = null") &&
                screen.contains("overlayLandingChannelKey = overlayPlayingChannelKey")
        )
    }

    @Test
    fun `entry keys and gate are unchanged plus the hardware Guide key`() {
        assertTrue(
            "the gate still requires live TV and an enabled lineup, and refuses a second open",
            activity.contains("private fun channelGuideCanOpen(): Boolean =") &&
                activity.contains("isLiveChannel &&") &&
                activity.contains("LiveChannelZapRegistry.zapEnabled() &&") &&
                activity.contains("!isGuideOverlayShowing &&")
        )
        assertTrue(
            "long-press OK still opens the guide",
            activity.contains("CHANNEL_GUIDE_LONG_PRESS_MS") &&
                activity.contains("showChannelGuide()")
        )
        assertTrue(
            "the GUIDE button still opens the guide",
            activity.contains("btnGuide?.setOnClickListener { showChannelGuide() }")
        )
        assertTrue(
            "the hardware Guide key opens the same overlay",
            activity.contains("KeyEvent.KEYCODE_GUIDE") &&
                activity.contains("if (!isGuideOverlayShowing) showChannelGuide()")
        )
    }

    @Test
    fun `tune and catch-up close the overlay while Back leaves the player untouched`() {
        assertTrue(
            "picking a channel closes the overlay and tunes through the zap path",
            activity.contains("private fun tuneToChannelFromOverlay(item: IptvChannelWithEpg)") &&
                activity.contains("dismissChannelGuide()") &&
                activity.contains("tuneToChannel(index, channel)")
        )
        assertTrue(
            "re-picking the playing channel only closes",
            activity.contains("val alreadyPlaying = channel.channelId == currentZapChannel()?.channelId") &&
                activity.contains("if (alreadyPlaying) {")
        )
        assertTrue(
            "catch-up closes the overlay before launching the recording",
            activity.contains("private fun playCatchupFromOverlay(") &&
                activity.contains("dismissChannelGuide()")
        )
        assertTrue(
            "Back closes the overlay and restores controls without pausing",
            activity.contains("isGuideOverlayShowing -> { dismissChannelGuide(); showControls(); return }") &&
                activity.contains("onBack = {") &&
                activity.contains("dismissChannelGuide()") &&
                activity.contains("showControls()")
        )
        assertTrue(
            "closing only hides the host and never touches the player",
            activity.contains("guideOverlayHost?.visibility = View.GONE") &&
                !activity.substringAfter("private fun dismissChannelGuide()")
                    .substringBefore("private fun tuneToChannelFromOverlay")
                    .contains("pause(")
        )
    }

    @Test
    fun `overlay mode is translucent, grid-only, preview-off, and hides setup and sports`() {
        assertTrue(
            "the background alpha is a named constant in the 0.85-0.90 range",
            screen.contains("private const val OVERLAY_GUIDE_BACKGROUND_ALPHA = 0.88f") &&
                screen.contains("KBVoid.copy(alpha = OVERLAY_GUIDE_BACKGROUND_ALPHA)")
        )
        assertFalse(
            "no blur or backdrop effect is used",
            screen.contains("blur(") || screen.contains("RenderEffect")
        )
        assertTrue(
            "overlay mode forces the grid and collapses the sidebar",
            screen.contains("if (overlayMode) {\n                // F3: the player overlay is always the grid") &&
                screen.contains("mutableStateOf(!overlayMode)")
        )
        assertTrue(
            "the corner preview is forced off in overlay mode",
            screen.contains("if (overlayMode) return@remember null") &&
                screen.contains("previewEnabled = gridPreviewEnabled && !overlayMode")
        )
        assertTrue(
            "setup, sports and the view toggle are hidden in overlay mode",
            screen.contains("showSetupButton = !overlayMode") &&
                screen.contains("onSportsClick = if (overlayMode) null else onOpenSports") &&
                screen.contains("showViewToggle = !overlayMode") &&
                screen.contains("showPreviewToggle = !overlayMode")
        )
        assertTrue(
            "Batch F: the overlay entry lands on the playing channel's CHANNEL COLUMN, not its now-cell, and anchors the time axis at now",
            grid.contains("refreshAxisOnEntry(if (overlayMode) \"overlay-entry\" else \"guide-entry\", \"live\")") &&
                grid.contains("rows.indexOfFirst { it.channelKey == overlayLandingChannelKey }") &&
                grid.contains("rowListState.scrollToItem(overlayRowIndex)") &&
                grid.contains("axisScrollJob?.cancel()") &&
                grid.contains("timeScroll.scrollTo(0)") &&
                grid.contains("channelRequesters[overlayRow.channelKey]") &&
                grid.contains("channel home=channel row=\$overlayRowIndex key=\${overlayRow.channelKey}") &&
                !grid.contains("overlayCellId") &&
                !grid.contains("scrollTimeTo(overlayRow")
        )
        assertTrue(
            "Batch F: the entry-focus trace home is channel for the playing row",
            grid.contains("grid entry-focus landed=\$target attempts=\$attempts ") &&
                grid.contains("else -> \"channel\"")
        )
        assertTrue(
            "the overlay effect selects the playing channel's group and arms entry focus",
            screen.contains("LaunchedEffect(overlayMode, overlayPlayingChannelKey, overlayPlayingItem?.channel?.id)") &&
                screen.contains("gridSidebarVisible = false") &&
                screen.contains("gridEntryFocusArmed = true")
        )
        assertTrue(
            "BackHandler is enabled in overlay mode",
            screen.contains("BackHandler(enabled = overlayMode || showSearch || showSetup || playlist == null)")
        )
    }

    @Test
    fun `Batch F right from the channel column enters the current program in overlay and standalone`() {
        val channelHandler = grid.slice("fun onChannelKey(rowIndex: Int, key: Key)", "fun onSidebarKey(")
        val right = channelHandler.slice("Key.DirectionRight -> {", "Key.DirectionUp -> {")
        assertTrue(
            "the cell covering now is chosen first, before any earliest-program fallback",
            right.contains("val first = row.cells.firstOrNull {") &&
                right.contains("nowMs >= it.startUtcMillis && nowMs < it.endUtcMillis") &&
                right.contains("} ?: row.cells.firstOrNull { !it.isGap }") &&
                right.indexOf("nowMs >= it.startUtcMillis && nowMs < it.endUtcMillis") in
                0 until right.indexOf("!it.isGap")
        )
        assertTrue(
            "the current-program landing is the same handler for overlay and standalone (no overlay branch in Right)",
            right.contains("handoffFocus(rowIndex, first, \"channel-right\")") &&
                !right.contains("overlayMode")
        )
    }

    @Test
    fun `B4 overlay left from the channel column opens the category door`() {
        val channelHandler = grid.slice("fun onChannelKey(rowIndex: Int, key: Key)", "fun onSidebarKey(")
        val left = channelHandler.slice("Key.DirectionLeft -> {", "Key.DirectionRight -> {")
        assertTrue(
            "the overlay channel-column Left opens the same group sidebar as standalone",
            left.contains("if (overlayMode) {") &&
                left.contains("grid handoff channel-left overlay-sidebar row=\$rowIndex") &&
                left.indexOf("if (overlayMode) {") in
                0 until left.indexOf("onSidebarVisibleChange(true)")
        )
        assertTrue(
            "choosing a group in overlay collapses the sidebar and lands on the playing channel",
            grid.contains("pendingEntryChannelKey = overlayLandingChannelKey") &&
                grid.contains("collapseSidebarForGrid(\"overlay-group\")") &&
                grid.contains("pendingGridEntry = true")
        )
        assertTrue(
            "standalone Left still brings the sidebar back on the selected group",
            left.contains("onSidebarVisibleChange(true)") &&
                left.contains("pendingSidebarFocus = true")
        )
        val cellHandler = grid.slice("fun onCellKey(", "fun onChannelKey(")
        assertTrue(
            "Left from cells keeps the axis-page then channel-column-at-past-edge chain in overlay too",
            cellHandler.contains("handoffFocus(rowIndex, target, \"cell-left\")") &&
                cellHandler.contains("pendingFocus = GridPendingFocus(") &&
                cellHandler.contains("handoffFocus(rowIndex, null, \"cell-left-to-channel\")")
        )
    }

    @Test
    fun `Batch F zap behind the overlay re-arms the channel-side entry at now`() {
        assertTrue(
            "a zap updates the playing key the overlay entry effect follows",
            activity.contains("if (isGuideOverlayShowing) guideOverlayPlayingKey.value = channel.channelId")
        )
        assertTrue(
            "the overlay effect re-selects the group, collapses the sidebar and re-arms the same entry grab",
            screen.contains("LaunchedEffect(overlayMode, overlayPlayingChannelKey, overlayPlayingItem?.channel?.id)") &&
                screen.contains("gridSidebarVisible = false") &&
                screen.contains("gridEntryFocusArmed = true")
        )
        val grab = grid.slice("LaunchedEffect(entryFocusArmed, rows)", "// F1.4 (spec 2026-12-17)")
        assertTrue(
            "the re-armed grab refreshes the axis at now before landing on the new playing channel column",
            grab.indexOf("refreshAxisOnEntry(if (overlayMode) \"overlay-entry\" else \"guide-entry\", \"live\")") in
                0 until grab.indexOf("rows.indexOfFirst { it.channelKey == overlayLandingChannelKey }") &&
                grab.contains("timeScroll.scrollTo(0)") &&
                grab.contains("channelRequesters[overlayRow.channelKey]") &&
                !grab.contains("scrollTimeTo(")
        )
    }

    @Test
    fun `CH plus and minus pass through the overlay and D-pad never seeks video`() {
        assertTrue(
            "CH+/CH- are handled before the overlay's key pass-through",
            activity.contains("if (isGuideOverlayShowing) {") &&
                activity.contains("KeyEvent.KEYCODE_CHANNEL_UP") &&
                activity.contains("KeyEvent.KEYCODE_CHANNEL_DOWN") &&
                activity.contains("zapByOffset(if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP) +1 else -1)")
        )
        assertTrue(
            "the overlay owns the D-pad instead of the video scrub path",
            activity.contains("if (isGuideOverlayShowing) {\n            return super.dispatchKeyEvent(event)\n        }")
        )
        assertTrue(
            "typed channel numbers tune through the overlay callback",
            screen.contains("if (overlayMode) {") &&
                screen.contains("latestOnPlayChannel?.invoke(target)")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(relative: String): String {
        val file = File(mainRoot(), "java/$relative")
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

    private fun resource(relative: String): String {
        val file = File(mainRoot(), "res/$relative")
        assertTrue("resource missing: $file", file.isFile)
        return file.readText()
    }
}
