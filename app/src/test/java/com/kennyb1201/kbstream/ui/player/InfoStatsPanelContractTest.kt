package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stats-for-nerds rows behind the INFO button (spec 2026-12-08).
 *
 * The panel itself is already pinned by [MpvInfoPanelContractTest] and the row
 * shapes by [PlayerInfoStatsTest] / [MpvInfoLinesTest]; this file holds the
 * wiring the two activities cannot otherwise prove from a JVM:
 *
 *  - both engines build the live block through the ONE shared composer, so the
 *    shared rows cannot drift in label or order;
 *  - the numbers each engine feeds it are the live reads the spec names
 *    (throughput, buffer bytes, rebuffers, display/AFR/HDR, decoder, host,
 *    fetch lanes, receive window, device);
 *  - a closed panel still costs nothing (the 1 s tick gates on visibility and
 *    is cancelled on the way out);
 *  - the source URL never reaches a row: only the formatter's host line does.
 */
class InfoStatsPanelContractTest {

    private val main by lazy { read(NATIVE_ACTIVITY) }
    private val mpv by lazy { read(MPV_ACTIVITY) }
    private val mpvView by lazy { read(MPV_VIEW) }
    private val stats by lazy { read(PLAYER_INFO_STATS) }
    private val mpvLines by lazy { read(MPV_INFO_LINES) }

    // ── one composer, both engines ────────────────────────────────────────

    @Test
    fun `both panels build the live block through the shared composer`() {
        val mainBuild = main.substringAfter("private fun buildInfoPanel() {")
            .substringBefore("\n    /**\n     * The decoder media3's own selector")
        assertEquals(
            "the main player builds the block once",
            1,
            count(mainBuild, "PlayerInfoStats.playbackBlock(")
        )
        val mpvBuild = mpv.substringAfter("private fun buildInfoPanel() {")
            .substringBefore("\n    /**\n     * The INFO panel's session half")
        assertEquals(
            "the MPV panel builds the block once",
            1,
            count(mpvBuild, "MpvInfoLines.playbackBlock(")
        )
        // And the MPV formatter is a mapping into the shared builder, not a
        // second implementation of the same rows.
        assertTrue(
            "the MPV formatter has its own copy of the block",
            mpvLines.contains("PlayerInfoStats.playbackBlock(")
        )
        assertTrue(
            "the shared builder no longer composes the one fixed row list",
            stats.contains("fun playbackBlock(facts: PlaybackFacts): String = facts.lines().joinToString(\"\\n\")")
        )
    }

    // ── the live reads each engine feeds it ───────────────────────────────

    @Test
    fun `the main player feeds the measured session numbers`() {
        val build = main.substringAfter("private fun buildInfoPanel() {")
            .substringBefore("\n    /**\n     * The decoder media3's own selector")
        listOf(
            "sampleThroughput()",
            "rebufferCount = sessionRebufferCount",
            "rebufferTotalMs = sessionRebufferTotalMs",
            "displayMode?.refreshRate",
            "panelAfrWhy(matcher)",
            // Through the guarded lookup both players use (2026-12-08): the
            // platform's default-display API needs 30 and this app ships to 26.
            "displayFor(this)?.hdrCapabilities?.supportedHdrTypes",
            "lanePool?.laneCount",
            "PlaybackSocketTuning.decision.used",
            "PlaybackSocketTuning.decision.granted",
            "deviceReads()"
        ).forEach { read ->
            assertTrue("the main player's block never reads $read", build.contains(read))
        }
        // Batch E2: the decoder row comes from the live renderers and the real
        // platform selector, never from the stored decoder preference.
        assertTrue(
            "the panel does not read the live renderer facts",
            build.contains("rendererFacts(selectedVideoFormat)")
        )
        assertTrue(
            "the selector lookup is gone",
            main.contains("videoDecoderInfo(selectedVideoFormat)") &&
                main.contains("MediaCodecSelector.DEFAULT")
        )
        assertTrue(
            "the decoder row uses the actual renderer",
            main.contains("RendererTruth.decoderLine(")
        )
        assertFalse(
            "the engine line is not hardcoded from the audio decoder pref",
            main.contains("appendAudioEngineLabel")
        )
        // The Exo rebuffer tally is fed at the stall boundary the PLAYER_PERF
        // trace uses, not read from a summary that only settles at session end.
        assertTrue("a rebuffer is never counted", main.contains("sessionRebufferCount++"))
        assertTrue(
            "the tally never adds the stall time",
            main.contains("sessionRebufferTotalMs += stalledMs")
        )
    }

    @Test
    fun `the MPV panel feeds mpv's measured numbers and this session's tally`() {
        val build = mpv.substringAfter("private fun buildInfoPanel() {")
            .substringBefore("\n    private fun refreshSettings()")
        assertTrue("the MPV block ignores the session half", build.contains("panelSession()"))
        val session = mpv.substringAfter("private fun panelSession(): MpvInfoLines.PlaybackSession {")
            .substringBefore("\n    private fun deviceReads()")
        listOf(
            "displayFor(this)?.mode",
            "matcher?.hasEngaged",
            "FrameRateDiagnostics.report.value.outcome",
            "sessionRebufferCount",
            "sessionRebufferTotalMs",
            "deviceReads()",
            "sourceUrl = currentUrl"
        ).forEach { read ->
            assertTrue("the MPV session never reads $read", session.contains(read))
        }
        // The tally itself is fed where a rebuffer ENDS.
        val tally = mpv.substringAfter("private fun onMpvBufferingChanged(buffering: Boolean) {")
            .substringBefore("\n    /**")
        assertTrue("a rebuffer is never counted", tally.contains("sessionRebufferCount++"))
        assertTrue(
            "the tally never adds the stall time",
            tally.contains("sessionRebufferTotalMs += stalledMs")
        )
    }

    // ── a closed panel still costs nothing ────────────────────────────────

    @Test
    fun `the one-second tick runs only while the panel is visible`() {
        assertTrue(
            "the main player's tick lost its visibility gate",
            main.contains("if (infoPanel.visibility != View.VISIBLE) return")
        )
        assertTrue(
            "the MPV tick lost its visibility gate",
            mpv.contains("if (!infoPanelVisible) return")
        )
    }

    @Test
    fun `hiding the panel stops the tick on both engines`() {
        val mainHide = main.substringAfter("private fun hideInfoPanel() {")
            .substringBefore("\n    /** Fills every info row")
        val mpvHide = mpv.substringAfter("private fun hideInfoPanel() {")
            .substringBefore("\n    /**\n     * Fills every INFO row")
        assertTrue(
            "the main player keeps refreshing a closed panel",
            mainHide.contains("infoRefreshHandler.removeCallbacks(infoRefreshRunnable)")
        )
        assertTrue(
            "MPV keeps refreshing a closed panel",
            mpvHide.contains("infoRefreshHandler.removeCallbacks(infoRefreshRunnable)")
        )
    }

    @Test
    fun `INFO opens and closes with the same press on the main player too`() {
        assertTrue(
            "the main player's INFO toggle is gone",
            main.contains("private fun toggleInfoPanel() {")
        )
        val toggle = main.substringAfter("private fun toggleInfoPanel() {")
            .substringBefore("\n    private fun hideInfoPanel()")
        assertTrue("the press does not close the panel", toggle.contains("hideInfoPanel()"))
        assertTrue("closing does not restore the bar", toggle.contains("showControls()"))
        assertTrue(
            "OK closes the readout",
            main.contains("KeyEvent.KEYCODE_ENTER -> { hideInfoPanel(); showControls(); true }")
        )
        assertTrue(
            "Back closes the readout",
            main.contains("infoPanel.visibility == View.VISIBLE -> { hideInfoPanel(); showControls(); return }")
        )
    }

    // ── no URL reaches a row ──────────────────────────────────────────────

    @Test
    fun `the panels pass the URL to the host formatter, never to a row`() {
        assertTrue(
            "the main player never hands its source URL to the block",
            main.contains("sourceUrl = currentUrl")
        )
        assertTrue(
            "MPV never hands its source URL to the block",
            mpv.contains("sourceUrl = currentUrl")
        )
        // A row assigned straight from the URL is the leak this test exists to
        // stop: the formatter strips it down to the host.
        assertFalse(
            "a row is filled from the raw URL",
            main.contains("infoPlayback.text = currentUrl") ||
                mpv.contains("infoPlayback?.text = currentUrl")
        )
        assertTrue(
            "the host row stops parsing the URL",
            stats.contains("fun hostLine(sourceUrl: String?)")
        )
    }

    // ── the shared block is the only wording ──────────────────────────────

    @Test
    fun `the shared labels exist once, in the shared formatter`() {
        listOf(
            "Throughput: ",
            "Buffered: ",
            "Rebuffers: ",
            "Display: ",
            "AFR: ",
            "Display HDR: ",
            "Host: ",
            "Fetch lanes: ",
            "Receive window: ",
            "Device: "
        ).forEach { label ->
            assertTrue(
                "the shared formatter no longer writes $label",
                count(stats, label) > 0
            )
            assertEquals(
                "the MPV formatter writes $label itself instead of delegating",
                0,
                count(mpvLines, label)
            )
        }
    }

    private fun count(text: String, needle: String): Int = text.split(needle).size - 1

    private fun read(relative: String): String {
        val file = File(findMainSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainSourceRoot(): File {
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
        const val NATIVE_ACTIVITY = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV_ACTIVITY = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
        const val PLAYER_INFO_STATS = "com/kennyb1201/kbstream/ui/player/PlayerInfoStats.kt"
        const val MPV_INFO_LINES = "com/kennyb1201/kbstream/ui/player/MpvInfoLines.kt"
    }
}
