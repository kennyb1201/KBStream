package com.kennyb1201.kbstream.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Settings writes frame lines of its own (F6, 2026-12-04).
 *
 * The field called Settings laggy, and it was the largest surface in the app
 * with no `frame:` line: Home, Library, Guide, Catalog and Detail all write one,
 * so "scrolling Settings is slow" was the one remaining complaint a paste could
 * not price. Worse, this screen has the shape most likely to be the cause - a
 * pane that is a plain `Column` inside a `verticalScroll` (SettingsContentHost),
 * i.e. every row composed and laid out at once, so a focus step that brings a
 * row into view re-lays out the whole column.
 *
 * Two sessions, the same label and line shapes as every other surface:
 *
 *  - `frame: settings` - the pane's own scroll;
 *  - `frame: settings-walk` - the D-pad steps, counted at the press because a
 *    step inside a pane already showing the next row is no scroll at all, and
 *    one step on first composition so the pane's OPEN is measured.
 *
 * Pins, not behaviour: what a paste has to be able to say is that these two
 * sessions exist and are fed. The numbers are the device's.
 */
class SettingsFrameMeterContractTest {

    private val settings by lazy { source(SETTINGS) }

    @Test
    fun `the pane's own scroll is metered`() {
        assertTrue(
            "the pane's ScrollState is the gesture, so that is what the meter reads",
            settings.contains("TrackScrollFrames(label = \"settings\", state = scroll)")
        )
        assertTrue(
            "and it is declared beside the state it meters, inside the host",
            settings.indexOf("private fun SettingsContentHost(") <
                settings.indexOf("TrackScrollFrames(label = \"settings\", state = scroll)")
        )
        assertTrue(
            "the scroll it meters is still the one the column is given",
            settings.contains("val scroll = rememberScrollState()") &&
                settings.contains(".then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)")
        )
    }

    @Test
    fun `the walk and the pane's open are sampled`() {
        assertTrue(
            "a walk line fed by the screen's own step counter",
            settings.contains("TrackFocusSteps(label = \"settings\", step = { settingsWalkStep })")
        )
        assertTrue(
            "the counter is screen state, so one session spans the steps",
            settings.contains("var settingsWalkStep by remember { mutableStateOf(0) }")
        )
        assertTrue(
            "the pane's OPEN contributes a step: the RIGHT that landed on the rail " +
                "row was the rail's press, not this pane's",
            settings.contains("LaunchedEffect(Unit) { settingsWalkStep++ }")
        )
        assertEquals(
            "both lines carry the `settings` label",
            2,
            Regex("""label = "settings"""").findAll(settings).count()
        )
    }

    @Test
    fun `a step is counted at the press`() {
        assertTrue(
            "the bump rides the root's existing key handler (the screensaver's), so " +
                "the screen gains no second listener",
            settings.contains("if (event.key.isSettingsWalkKey()) settingsWalkStep++") &&
                settings.indexOf("screensaver.onActivity()") <
                settings.indexOf("if (event.key.isSettingsWalkKey()) settingsWalkStep++")
        )
        assertTrue(
            "directions only - SELECT and BACK move nothing",
            settings.contains("private fun Key.isSettingsWalkKey(): Boolean =") &&
                listOf("DirectionUp", "DirectionDown", "DirectionLeft", "DirectionRight")
                    .all { settings.contains("Key.$it") }
        )
    }

    @Test
    fun `the frame-metrics callback checks for a session before reading it`() {
        val meter = source(FRAME_METRICS)
        assertTrue(
            "the idle path must not pay six getMetric calls",
            meter.contains("{ _, metrics, _ -> if (UiFrameTrace.isRunning()) record(metrics) }")
        )
        assertTrue(
            "and it still records exactly the six phases the line prints",
            meter.contains("UiFrameTrace.noteFramePhases(") &&
                listOf(
                    "FrameMetrics.ANIMATION_DURATION",
                    "FrameMetrics.LAYOUT_MEASURE_DURATION",
                    "FrameMetrics.DRAW_DURATION",
                    "FrameMetrics.SYNC_DURATION",
                    "FrameMetrics.COMMAND_ISSUE_DURATION",
                    "FrameMetrics.TOTAL_DURATION"
                ).all { meter.contains(it) }
        )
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
        const val SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val FRAME_METRICS = "com/kennyb1201/kbstream/data/reporting/FrameMetricsMeter.kt"
    }
}
