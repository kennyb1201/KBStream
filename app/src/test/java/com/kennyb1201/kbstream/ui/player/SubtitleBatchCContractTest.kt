package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C contracts: offset truth, cue duration, mid-cue re-timing, and audio
 * delay availability. Read from the sources, like the other player contracts,
 * because these paths need a player/surface (or libmpv/libass) to execute.
 */
class SubtitleBatchCContractTest {

    private val native: String by lazy { read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val panel: String by lazy { read("com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt") }
    private val mpvView: String by lazy { read("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt") }
    private val mpvActivity: String by lazy { read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt") }

    private fun read(relative: String): String {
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

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }

    @Test
    fun `C1 positive delay and negative advance on every Exo subtitle path`() {
        val tick = native.slice("fun updateFromPosition() {", "private fun cueAt(")
        assertTrue(tick.contains("player.currentPosition - subtitleOffsetMs.toLong()"))
        assertFalse("sidecar must not add the offset to the playhead", tick.contains("currentPosition + subtitleOffsetMs"))

        val ass = native.slice("private fun scheduleAssFrame() {", "private fun applyAssFrame(")
        assertTrue(ass.contains("val timeMs = player.currentPosition - subtitleOffsetMs"))
        assertTrue(ass.contains("(exoPlayer?.currentPosition ?: 0L) - subtitleOffsetMs"))
        assertFalse("ASS must not add the offset to the playhead", ass.contains("currentPosition + subtitleOffsetMs"))

        assertTrue(
            "MPV already applies positive delay and keeps the sign",
            mpvView.contains("MpvBackend.setPropertyDouble(\"sub-delay\", ms / 1000.0)")
        )
        assertTrue(
            "MPV passes the chosen offset straight through",
            mpvActivity.contains("surface?.setSubtitleDelayMs(subtitleOffsetMs)")
        )
    }

    @Test
    fun `C1 negative-offset disclosure does not fire for paths that can advance`() {
        val body = native.slice(
            "private fun discloseNegativeOffsetIfItCannotApply(ms: Int) {",
            "private fun nudgeSubtitleOffset("
        )
        assertTrue(body.contains("if (externalSubtitleCues.isNotEmpty()) return"))
        assertTrue(body.contains("if (sidecarRenderedByApp) return"))
        assertTrue(body.contains("if (assOverlayOwns()) return"))
        assertTrue(body.contains("if (subtitleCueHandler?.hasDrawnBitmapCues == true) return"))
    }

    @Test
    fun `C2 bitmap offset controls paint unavailable and never move the number`() {
        val control = native.slice("private fun refreshSubtitleOffsetControl() {", "private fun applySubtitleStyle()")
        assertTrue(control.contains("val limited = subtitleCueHandler?.hasDrawnBitmapCues == true"))
        assertTrue(control.contains("btn.isEnabled = !limited"))
        assertTrue(control.contains("R.string.player_picker_unavailable"))
        assertTrue(control.contains("R.string.settings_1_value"))

        val nudge = native.slice("private fun nudgeSubtitleOffset(stepMs: Int) {", "private fun onIntroStampOffered(")
        val guard = nudge.indexOf("subtitleCueHandler?.hasDrawnBitmapCues == true")
        val choose = nudge.indexOf("PlayerTrackBridge.chooseSubtitleOffset(")
        assertTrue("bitmap guard must be present", guard >= 0)
        assertTrue("bitmap guard must run before the bridge moves the value", guard < choose)

        val show = native.slice("private fun showBitmapCues(", "private fun clearBitmapCues(")
        assertTrue(show.contains("refreshSubtitleOffsetControl()"))
        val clear = native.slice("private fun clearBitmapCues(", "private fun applyBitmapCueGeometry(")
        assertTrue(clear.contains("refreshSubtitleOffsetControl()"))
    }

    @Test
    fun `C3 C4 pipeline preserves cue duration and re-evaluates instead of flashing`() {
        val reconcile = native.slice("private fun reconcilePipelineCues() {", "private fun showBitmapCues(")
        assertTrue(reconcile.contains("val axisMs = nowMs - offsetMs"))
        assertTrue(reconcile.contains("segment.startAuthoredMs <= axisMs"))
        assertTrue(reconcile.contains("axisMs < end"))
        assertTrue(reconcile.contains("endAuthoredMs + offsetMs"))
        assertTrue(reconcile.contains("segment.startAuthoredMs + offsetMs"))
        assertFalse(
            "the old fixed-delay show must not remain",
            native.contains("handler.postDelayed(delayedShow, subtitleOffsetMs.toLong())")
        )

        val remember = native.slice("private fun rememberPipelineGroup(", "private fun reconcilePipelineCues(")
        assertTrue(
            "the authored group is retained for its shifted window",
            remember.contains("pipelineSegments.add(PipelineSegment(cueGroup.cues, nowMs))")
        )
        assertTrue("the open segment closes at the next authored hand-off", remember.contains("open.endAuthoredMs = nowMs"))

        val reapply = native.slice("fun reapplyOffset() {", "fun refreshStyle() {")
        assertTrue(reapply.contains("updateFromPosition()"))
        assertTrue(reapply.contains("reconcilePipelineCues()"))
        assertFalse("offset nudge must not render a pending cue immediately", reapply.contains("renderText(currentCueText())"))

        val style = native.slice("fun refreshStyle() {", "fun updateFromPosition()")
        assertTrue(style.contains("reconcilePipelineCues()"))
        assertFalse("style refresh must not render a pending cue immediately", style.contains("renderText(currentCueText())"))
    }

    @Test
    fun `C5 Exo audio delay is gated while passthrough or tunneling is active`() {
        val audio = native.slice("private fun audioFormatIsBitstream(): Boolean {", "private fun restateAudioChainIfTunneling(")
        assertTrue(audio.contains("internal fun audioPassthroughActive(): Boolean"))
        assertTrue(audio.contains("audioTunneledActive || (!audioDecodeToPcmActive && audioFormatIsBitstream())"))
        assertTrue(audio.contains("internal fun audioDelayAvailable(): Boolean = !audioPassthroughActive()"))

        val create = native.slice("private fun createPlayer() {", "private fun createPlayerListener()")
        assertTrue("every build clears the tunnel latch", create.contains("audioTunneledActive = false"))
        assertTrue("the tunnel branch sets the latch", create.contains("audioTunneledActive = true"))

        val click = panel.slice("val audioSteps =", "audioDelayZeroPill =")
        val guard = click.indexOf("if (activity.audioDelayAvailable())")
        val choose = click.indexOf("PlayerTrackBridge.chooseAudioDelay(")
        assertTrue("audio delay pills must check availability", guard >= 0)
        assertTrue("the check must run before any delay write", guard < choose)

        val refresh = panel.slice("fun refresh() {", "private fun stepDialogue(")
        assertTrue(refresh.contains("val audioDelayAvailable = activity.audioDelayAvailable()"))
        assertTrue(refresh.contains("view.isEnabled = audioDelayAvailable"))
        assertTrue(refresh.contains("view.alpha = if (audioDelayAvailable) 1f else 0.35f"))
        assertFalse("refresh must not clear the stored delay", refresh.contains("chooseAudioDelay("))
    }
}
