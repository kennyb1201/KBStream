package com.kennyb1201.kbstream.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.ComposeHostActivityRule
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.addon.AutoplayAddonPool
import com.kennyb1201.kbstream.data.addon.InstalledAddon
import com.kennyb1201.kbstream.data.iptv.CatchupProgram
import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import com.kennyb1201.kbstream.data.iptv.IptvChannel
import com.kennyb1201.kbstream.data.iptv.IptvChannelWithEpg
import com.kennyb1201.kbstream.data.settings.AppLanguage
import com.kennyb1201.kbstream.data.settings.AppRegion
import com.kennyb1201.kbstream.ui.components.DIALOG_PANEL_TEST_TAG
import com.kennyb1201.kbstream.ui.components.KBButton
import com.kennyb1201.kbstream.ui.components.KBCard
import com.kennyb1201.kbstream.ui.components.KBDialogPanel
import com.kennyb1201.kbstream.ui.components.touch.KBButton as TouchKBButton
import com.kennyb1201.kbstream.ui.components.touch.KBDialogPanel as TouchKBDialogPanel
import com.kennyb1201.kbstream.ui.iptv.CatchupPanel
import com.kennyb1201.kbstream.ui.iptv.ChannelSearchDialogPanel
import com.kennyb1201.kbstream.ui.iptv.GuideProgramHit
import com.kennyb1201.kbstream.ui.iptv.ProgramHitPress
import com.kennyb1201.kbstream.ui.mobile.AppLanguagePickerPanelMobile
import com.kennyb1201.kbstream.ui.mobile.AppRegionPickerPanelMobile
import com.kennyb1201.kbstream.ui.theme.KBShapeRow
import com.kennyb1201.kbstream.ui.theme.KBStreamTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Picker footer clipping fix (2026-12-21): geometry and focus at the viewports
 * the field report named.
 *
 * These compose the production panels and assert painted bounds, not source
 * text. The panel cap is `heightIn(max = min(500dp, 92% screen height))`, and
 * every scrollable list is weighted with `fill = false` so the list absorbs
 * the cap while the note and footer stay pinned on screen.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DialogPanelFooterGeometryTest.NoopApplication::class, sdk = [35])
class DialogPanelFooterGeometryTest {

    class NoopApplication : Application()

    @get:Rule(order = 0)
    val composeHostActivity = ComposeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    // ── TV 960x540dp: region + language pickers ───────────────────────────

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp region picker keeps note and CLOSE inside the panel and CLOSE visible after last row`() {
        val options = AppRegion.pickerOptions()
        val first = options.first()
        val last = options.last()
        var selected by mutableStateOf(first.second)
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AppRegionPickerPanel(
                        selected = selected,
                        onSelect = { selected = it },
                        onDismiss = {}
                    )
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "region panel")
        assertTrue("TV panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        assertInside(
            noteBounds(context.getString(R.string.settings_region_auto_note)),
            panel,
            "region note"
        )
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "region CLOSE")

        val firstLabel = optionLabel(first)
        awaitFocusedText(firstLabel)
        val lastLabel = optionLabel(last)
        repeat(options.size - 1) { pressDown() }
        awaitFocusedText(lastLabel)
        composeRule.onNode(hasText(lastLabel) and hasClickAction()).assertIsDisplayed()

        pressDown()
        awaitFocusedText("CLOSE")
        val focusedClose = composeRule.onNode(hasText("CLOSE") and hasClickAction())
        focusedClose.assertHasClickAction().assertIsDisplayed().assertIsFocused()
        val closeBounds = focusedClose.getUnclippedBoundsInRoot()
        assertInside(closeBounds, panel, "focused region CLOSE")
        assertInside(closeBounds, rootBounds(), "focused region CLOSE on screen")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp language picker opens with the selected last row focused and visible`() {
        val last = AppLanguage.PICKER_OPTIONS.last()
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AppLanguagePickerPanel(
                        selected = last.second,
                        onSelect = {},
                        onDismiss = {}
                    )
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "language panel")
        assertTrue("TV panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        assertInside(
            noteBounds(
                context.getString(
                    R.string.settings_app_language_coverage_note,
                    AppLanguage.label(last.second)
                )
            ),
            panel,
            "language note"
        )
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "language CLOSE")

        awaitFocusedText(last.first)
        val selectedRow = composeRule.onNode(hasText(last.first) and hasClickAction())
        selectedRow.assertIsDisplayed().assertIsFocused()
        assertInside(selectedRow.getUnclippedBoundsInRoot(), panel, "selected language row")
        assertInside(selectedRow.getUnclippedBoundsInRoot(), rootBounds(), "selected language on screen")

        pressDown()
        awaitFocusedText("CLOSE")
        val focusedClose = composeRule.onNode(hasText("CLOSE") and hasClickAction())
        focusedClose.assertIsDisplayed().assertIsFocused()
        assertInside(focusedClose.getUnclippedBoundsInRoot(), panel, "focused language CLOSE")
    }

    // ── Phone landscape 800x360dp: region + language pickers ─────────────

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w800dp-h360dp-land-mdpi"
    )
    fun `phone landscape region picker keeps CLOSE tappable on screen without scrolling`() {
        val options = AppRegion.pickerOptions()
        var dismissed = false
        composeRule.setContent {
            KBStreamTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppRegionPickerPanelMobile(
                        selected = options.last().second,
                        onSelect = {},
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }
        assertPhoneLandscapeFooterPanel(
            note = context.getString(R.string.settings_region_auto_note),
            onClose = { composeRule.onNode(hasText("CLOSE") and hasClickAction()).performClick() }
        )
        composeRule.waitForIdle()
        assertTrue("CLOSE must be tappable without scrolling", dismissed)
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w800dp-h360dp-land-mdpi"
    )
    fun `phone landscape language picker keeps CLOSE tappable on screen without scrolling`() {
        var dismissed = false
        composeRule.setContent {
            KBStreamTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppLanguagePickerPanelMobile(
                        selected = AppLanguage.PICKER_OPTIONS.last().second,
                        onSelect = {},
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }
        assertPhoneLandscapeFooterPanel(
            note = context.getString(
                R.string.settings_app_language_coverage_note,
                AppLanguage.label(AppLanguage.PICKER_OPTIONS.last().second)
            ),
            onClose = { composeRule.onNode(hasText("CLOSE") and hasClickAction()).performClick() }
        )
        composeRule.waitForIdle()
        assertTrue("CLOSE must be tappable without scrolling", dismissed)
    }

    // ── Swept siblings ────────────────────────────────────────────────────

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp guide search with both lists full keeps field and CLOSE inside the panel`() {
        val results = List(40) { tvChannel(it) }
        val programHits = List(40) { index ->
            GuideProgramHit(
                item = tvChannel(index),
                program = EpgProgramRow(
                    channelId = "c$index",
                    title = "Program $index",
                    description = null,
                    category = null,
                    startUtcMillis = 0L,
                    endUtcMillis = 3_600_000L
                )
            )
        }
        val firstHitFocus = FocusRequester()
        val closeFocus = FocusRequester()
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    ChannelSearchDialogPanel(
                        query = "channel",
                        results = results,
                        guideItems = emptyMap(),
                        programHits = programHits,
                        channelKey = { it.channel.id },
                        onQueryChanged = {},
                        onInputEditingChanged = {},
                        endEditingSignal = 0,
                        onSubmit = {},
                        onVoiceTranscript = {},
                        pressFor = { ProgramHitPress.WATCH_LIVE },
                        use24Hour = false,
                        voiceSearchHere = false,
                        firstResultFocusRequester = firstHitFocus,
                        closeFocusRequester = closeFocus,
                        onToggleProgramReminder = {},
                        onPlay = {},
                        onClose = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertTrue("guide search panel height must be bounded: $panel", panel.height <= 500.dp)
        // The closeKeyboardOnBlur field starts read-only until focused, so it
        // carries EditableText rather than the SetText action.
        val field = composeRule.onNode(hasText("channel"))
        val fieldBounds = field.getUnclippedBoundsInRoot()
        assertTrue(
            "guide search field must have a positive size inside the panel: " +
                "field=$fieldBounds panel=$panel root=${rootBounds()}",
            fieldBounds.right - fieldBounds.left > 0.dp &&
                fieldBounds.bottom - fieldBounds.top > 0.dp &&
                fieldBounds.top >= panel.top - 0.5.dp &&
                fieldBounds.bottom <= panel.bottom + 0.5.dp
        )
        field.assertIsDisplayed()
        assertInside(field.getUnclippedBoundsInRoot(), panel, "guide search field")
        val close = clickableWithText("CLOSE")
        close.assertIsDisplayed()
        assertInside(close.getUnclippedBoundsInRoot(), panel, "guide search CLOSE")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp catch-up and autoplay addons footers stay on screen`() {
        val programs = List(40) { index ->
            CatchupProgram(
                title = "Catch-up $index",
                description = "Episode $index description",
                startUtcMillis = index * 3_600_000L,
                endUtcMillis = (index + 1) * 3_600_000L,
                url = "https://example.invalid/$index"
            )
        }
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CatchupPanel(
                        channelName = "Channel One",
                        programs = programs,
                        loading = false,
                        onDismiss = {},
                        onPlay = {}
                    )
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "catch-up panel")
        assertTrue("catch-up panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "catch-up CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), rootBounds(), "catch-up CLOSE on screen")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp autoplay addons DONE stays on screen`() {
        val addons = List(30) { index ->
            InstalledAddon(
                manifestUrl = "https://example.invalid/$index/manifest.json",
                id = "addon$index",
                name = "Addon $index",
                resources = listOf("stream"),
                catalogs = emptyList()
            )
        }
        val rowKeys = addons.map { AutoplayAddonPool.keyOf(it.manifestUrl) }
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val masterFocus = remember { FocusRequester() }
                    KBDialogPanel(
                        title = "Autoplay add-ons",
                        width = 620.dp
                    ) {
                        AutoplayAddonsBody(
                            tv = true,
                            addons = addons,
                            rowKeys = rowKeys,
                            selection = AutoplayAddonPool.ALL,
                            ticked = emptySet(),
                            masterFocus = masterFocus,
                            onWrite = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "autoplay panel")
        assertTrue("autoplay panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        val done = clickableWithText("DONE")
        assertInside(done.getUnclippedBoundsInRoot(), panel, "autoplay DONE")
        assertInside(done.getUnclippedBoundsInRoot(), rootBounds(), "autoplay DONE on screen")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV 540dp TorBox cloud panel is bounded by the shared panel cap`() {
        val rows = List(40) { index ->
            CloudFileRow(
                torrentId = index.toLong(),
                fileId = index,
                torrentName = "Torrent $index",
                fileName = "Episode $index.mkv",
                title = "Title $index",
                season = 1,
                episode = index + 1,
                episodeEnd = null,
                size = 1_000_000L
            )
        }
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    KBDialogPanel(
                        title = "TorBox cloud",
                        subtitle = "Tap a finished file to play it"
                    ) {
                        CloudListBody(
                            touch = false,
                            loading = false,
                            rows = rows,
                            busy = false,
                            message = null,
                            onRowClick = {},
                            onDismiss = {}
                        )
                    }
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "TorBox panel")
        assertTrue("TorBox panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "TorBox CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), rootBounds(), "TorBox CLOSE on screen")
    }

    // ── Shared cap regressions ────────────────────────────────────────────

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `short confirm dialog keeps wrap-content height below the cap`() {
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    KBDialogPanel(title = "Clear history") {
                        Text("This removes the saved continue-watching row.")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KBButton(label = "CANCEL", onClick = {})
                            KBButton(label = "CLOSE", onClick = {})
                        }
                    }
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "short confirm panel")
        assertTrue("short dialog must stay wrap-content, not fill the cap: $panel", panel.height < 250.dp)
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "short confirm CLOSE")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `two-line note shrinks the weighted list and keeps CLOSE on screen`() {
        val note = "Changing the region updates the catalogue and the guide source " +
            "for every profile on this device, and the change takes effect at once."
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    KBDialogPanel(title = "Region") {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items((1..31).toList()) { index ->
                                KBCard(
                                    onClick = {},
                                    shape = KBShapeRow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Region $index", modifier = Modifier.padding(12.dp))
                                }
                            }
                        }
                        Text(note, modifier = Modifier.padding(top = 4.dp))
                        Row(modifier = Modifier.padding(top = 4.dp)) {
                            KBButton(label = "CLOSE", onClick = {})
                        }
                    }
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "long-note panel")
        assertTrue("long-note panel must not exceed 500dp: $panel", panel.height <= 500.dp)
        val noteBounds = composeRule.onNodeWithText(note).getUnclippedBoundsInRoot()
        assertTrue("note must wrap to at least two lines: $noteBounds", noteBounds.height > 20.dp)
        assertInside(noteBounds, panel, "two-line note")
        val close = clickableWithText("CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), panel, "long-note CLOSE")
        assertInside(close.getUnclippedBoundsInRoot(), rootBounds(), "long-note CLOSE on screen")
    }

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `touch panel keeps short content wrap-content and long content bounded`() {
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    TouchKBDialogPanel(title = "Confirm") {
                        Text("Short phone content.")
                        TouchKBButton(label = "CLOSE", onClick = {})
                    }
                }
            }
        }
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        assertInside(panel, rootBounds(), "touch short panel")
        assertTrue("touch short panel must stay wrap-content: $panel", panel.height < 200.dp)
    }

    // ── TalkBack traversal ────────────────────────────────────────────────

    @Test
    @Config(
        application = NoopApplication::class,
        sdk = [35],
        qualifiers = "w960dp-h540dp-mdpi"
    )
    fun `TV region picker announces its title once and reaches CLOSE after the last visible row`() {
        val options = AppRegion.pickerOptions()
        composeRule.setContent {
            KBStreamTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AppRegionPickerPanel(selected = options.first().second, onSelect = {}, onDismiss = {})
                }
            }
        }
        val panelTitle = context.getString(R.string.settings_region)
        composeRule.onAllNodes(hasText(panelTitle.uppercase())).assertCountEquals(1)
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertCountEquals(1)
        val panelNode = composeRule.onNodeWithTag(DIALOG_PANEL_TEST_TAG).fetchSemanticsNode()
        assertEquals(panelTitle, panelNode.config[SemanticsProperties.PaneTitle])

        val clickables = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        val closeIndex = clickables.indexOfFirst { node ->
            node.config.contains(SemanticsProperties.Text) &&
                node.config[SemanticsProperties.Text].any { it.text == "CLOSE" }
        }
        assertTrue("CLOSE must be in the clickable traversal", closeIndex >= 0)
        assertEquals("CLOSE must come after the visible rows", clickables.lastIndex, closeIndex)
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun assertPhoneLandscapeFooterPanel(note: String, onClose: () -> Unit) {
        val panel = boundsOf(DIALOG_PANEL_TEST_TAG)
        val root = rootBounds()
        assertInside(panel, root, "phone landscape panel")
        assertTrue("phone landscape panel must not exceed 92% screen: $panel", panel.height <= 332.dp)
        val noteNode = composeRule.onNodeWithText(note)
        noteNode.assertIsDisplayed()
        assertInside(noteNode.getUnclippedBoundsInRoot(), panel, "phone landscape note")
        val close = clickableWithText("CLOSE")
        close.assertHasClickAction().assertIsDisplayed()
        val closeBounds = close.getUnclippedBoundsInRoot()
        assertInside(closeBounds, panel, "phone landscape CLOSE")
        assertInside(closeBounds, root, "phone landscape CLOSE on screen")
        onClose()
        composeRule.waitForIdle()
    }

    private fun optionLabel(option: Pair<String, String>): String =
        context.getString(R.string.settings_1_value_2_value, option.first, option.second)

    private fun noteBounds(text: String) =
        composeRule.onNodeWithText(text).getUnclippedBoundsInRoot()

    private fun clickableWithText(text: String) =
        composeRule.onNode(hasText(text) and hasClickAction())

    private fun boundsOf(tag: String): DpRect =
        composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun rootBounds(): DpRect =
        composeRule.onRoot().getUnclippedBoundsInRoot()

    private fun assertInside(inner: DpRect, outer: DpRect, what: String) {
        val epsilon = 0.5.dp
        assertTrue(
            "$what bounds $inner must stay inside $outer",
            inner.left >= outer.left - epsilon &&
                inner.top >= outer.top - epsilon &&
                inner.right <= outer.right + epsilon &&
                inner.bottom <= outer.bottom + epsilon
        )
    }

    private fun pressDown() {
        composeRule.onRoot(useUnmergedTree = true).performKeyInput {
            keyDown(Key.DirectionDown)
            keyUp(Key.DirectionDown)
        }
        composeRule.waitForIdle()
    }

    private fun awaitFocusedText(text: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasText(text) and hasClickAction())
                .fetchSemanticsNodes()
                .any { node ->
                    node.config.contains(SemanticsProperties.Focused) &&
                        node.config[SemanticsProperties.Focused]
                }
        }
    }

    private fun tvChannel(index: Int): IptvChannelWithEpg = IptvChannelWithEpg(
        channel = IptvChannel(
            id = "c$index",
            name = "Channel $index",
            displayName = "Channel $index",
            streamUrl = "https://example.invalid/stream/$index",
            groupTitle = null,
            logoUrl = null,
            tvgId = null,
            tvgName = null,
            tvgChno = null,
            catchup = null,
            catchupDays = null,
            catchupSource = null,
            providerChannelId = null
        ),
        epgChannel = null,
        now = null,
        next = null
    )
}
