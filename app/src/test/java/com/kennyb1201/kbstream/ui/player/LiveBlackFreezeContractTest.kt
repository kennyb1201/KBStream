package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KBStream Live TV black/freeze fix (batches A-D).
 *
 * The behaviour rules live in [LiveStallWatchdog] and are unit-tested there;
 * this pins the wiring that a field paste depends on: the preview really
 * releases, live startup really reconnects through the ladder, the buffer
 * tuple is the raised live profile, and every new diagnostic counter is
 * surfaced in the report.
 */
class LiveBlackFreezeContractTest {

    private val guide by lazy { read("ui/iptv/GuideGridView.kt") }
    private val player by lazy { read("ui/player/NativePlayerActivity.kt") }
    private val watchdog by lazy { read("ui/player/LiveStallWatchdog.kt") }
    private val diagnostics by lazy { read("data/reporting/Diagnostics.kt") }
    private val liveDiag by lazy { read("data/reporting/LivePlaybackDiagnostics.kt") }

    @Test
    fun `A1 preview releases player and lease when full-screen playback is active`() {
        val preview = guide.substringAfter("private fun GridPreview(")
            .substringBefore("/**\n * F14: the focused program")
        assertTrue(
            preview.contains("val previewPlayer = remember(previewSource, explicit, playerActive)")
        )
        val dispose = preview.substringAfter("onDispose {\n            runCatching {")
            assertTrue(dispose.contains("player.stop()"))
        assertTrue(dispose.contains("player.clearMediaItems()"))
        assertTrue(dispose.contains("player.release()"))
        assertTrue(dispose.contains("previewLease?.release()"))
        assertTrue(dispose.indexOf("player.stop()") < dispose.indexOf("player.clearMediaItems()"))
        assertTrue(dispose.indexOf("player.clearMediaItems()") < dispose.indexOf("player.release()"))
        assertTrue(preview.contains("notePreviewLeaseClaimed()"))
        assertTrue(preview.contains("notePreviewLeaseReleased()"))
    }

    @Test
    fun `B1 live startup uses the reconnect ladder, resets on zap and never errors first`() {
        val arm = player.substringAfter("private fun armStartupWatchdog() {")
            .substringBefore("private fun tickStartupWatchdog(")
        assertFalse("live no longer skips the startup watchdog", arm.contains("if (isLiveChannel) return"))
        assertTrue(arm.contains("noteLiveSession(isLiveChannel)"))

        val tick = player.substringAfter("private fun tickStartupWatchdog(token: Int) {")
            .substringBefore("private fun armBlackVideoWatchdog()")
        val liveBranch = tick.substringAfter("if (isLiveChannel) {")
            .substringBefore("if (state == Player.STATE_READY || state == Player.STATE_ENDED) return")
        assertTrue(liveBranch.contains("liveStartupWatchdogAction("))
        assertTrue(liveBranch.contains("scheduleRetry()"))
        assertTrue(liveBranch.contains("playback.zap_never_ready"))
        assertTrue(liveBranch.contains("noteZapNeverReady("))
        assertTrue(liveBranch.contains("startup-reconnect"))
        assertFalse(liveBranch.contains("errorContainer.visibility = View.VISIBLE"))

        val recreate = player.substringAfter("private fun recreatePlayer(")
            .substringBefore("private fun createPlayerListener()")
        assertTrue(recreate.contains("startupWatchdogToken++"))

        val light = player.substringAfter("private fun lightSwitchLiveChannel() {")
            .substringBefore("private fun maybeDownshiftOnRebuffer(")
        assertTrue(light.contains("startupWatchdogToken++"))
        assertTrue(light.contains("armStartupWatchdog()"))

        assertTrue(watchdog.contains("LIVE_STARTUP_QUIET_MS"))
        assertTrue(watchdog.contains("LIVE_STARTUP_CAP_MS = 45_000L"))
        assertTrue(watchdog.contains("internal fun liveStartupWatchdogAction("))
    }

    @Test
    fun `C1 live profile is 10 30 4 4 while VOD stays 15 60 6 5`() {
        assertTrue(
            player.contains(
                "val bufferDurations = if (resolvedBufferMode == 1) intArrayOf(10_000, 30_000, 4_000, 4_000)\n" +
                    "        else intArrayOf(15_000, 60_000, 6_000, 5_000)"
            )
        )
    }

    @Test
    fun `D1 diagnostics surface lease, live state, zap span, stall split and trims`() {
        assertTrue(player.contains("notePreviewAtTune(previewHeld)"))
        assertTrue(player.contains("activeRole(url) == com.kennyb1201.kbstream.data.iptv.LiveStreamConnectionGate.Role.PREVIEW"))
        assertTrue(player.contains("noteStallMicro(stalledMs)"))
        assertTrue(player.contains("noteStallReal(stalledMs)"))
        assertTrue(player.contains("noteStallReal(quietMs)"))
        assertTrue(player.contains("noteTrim(levelName, duringPlayback)"))
        assertTrue(player.contains("duringPlayback=\$duringPlayback"))
        assertTrue(player.contains("noteTuneStarted()"))
        assertTrue(player.contains("noteLiveState("))

        assertTrue(diagnostics.contains("report.appendLine(LivePlaybackDiagnostics.line())"))
        assertTrue(diagnostics.contains("playback.zap_never_ready"))
        assertTrue(diagnostics.contains("\" zap-never-ready=\""))
        assertTrue(diagnostics.contains("stalls-micro="))
        assertTrue(diagnostics.contains("stalls-real="))
        assertTrue(diagnostics.contains("trims-playing="))

        listOf(
            "firstFrame=\$firstFrame",
            "pos=\${positionMs}ms",
            "buf=\${bufferedMs}ms",
            "quiet=\${quietMs}ms",
            "watchdog=\$watchdog",
            "zap-never-ready=",
            "micro=\$microStalls",
            "real=\$realStalls",
            "trim-playing=\$trimsDuringPlayback",
            "preview-lease held=\$previewHeld",
            "released=\$previewReleased",
            "at-tune=\$previewAtTune",
        ).forEach { token ->
            assertTrue("live diagnostics line must carry $token", liveDiag.contains(token))
        }
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
