package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C2: the INFO panel display localizer.
 *
 * Only known row labels are swapped for display; values, unknown labels and
 * every diagnostics paste stay English. The pure formatters are untouched.
 */
class PlayerInfoUiTest {

    private val table = mapOf(
        "Resolution" to "Auflösung",
        "Codec" to "Codec",
        "Bitrate" to "Bitrate",
        "Channels" to "Kanäle",
        "File" to "Datei"
    )

    private fun localize(block: String): String =
        PlayerInfoUi.localizeBlock(block) { table[it] }

    @Test
    fun `row labels are localized while values stay intact`() {
        val block = "Resolution: 1920×1080 (1080p)\nCodec: H.264\nBitrate: 6000 kbps"
        assertEquals(
            "Auflösung: 1920×1080 (1080p)\nCodec: H.264\nBitrate: 6000 kbps",
            localize(block)
        )
    }

    @Test
    fun `bullet segments inside one line localize their own labels`() {
        val block = "ENG • EAC3 • 6ch • 640 kbps\nLanguage: EN • Channels: 6"
        assertEquals(
            "ENG • EAC3 • 6ch • 640 kbps\nLanguage: EN • Kanäle: 6",
            localize(block)
        )
        assertEquals(
            "Drawn by: external subtitle file • Datei: sub.srt",
            localize("Drawn by: external subtitle file • File: sub.srt")
        )
    }

    @Test
    fun `unknown labels and plain lines are left alone`() {
        val block = "Waiting for the file to open\nDolby Vision P5 — GL color correction active\nHost: cdn.example"
        assertEquals(block, localize(block))
        assertEquals("", localize(""))
    }

    @Test
    fun `both activities localize the info blocks for display`() {
        val native = read("NativePlayerActivity.kt")
        listOf(
            "infoVideo.text = PlayerInfoUi.localizeBlock(this, buildString {",
            "infoPlayback.text = PlayerInfoUi.localizeBlock(",
            "infoAudio.text = PlayerInfoUi.localizeBlock(",
            "infoSubtitles.text = PlayerInfoUi.localizeBlock("
        ).forEach { pin ->
            assertTrue("the main player's panel must wrap: $pin", native.contains(pin))
        }
        val mpv = read("MpvPlayerActivity.kt")
        assertTrue(
            "MPV's file row is localized",
            mpv.contains("MpvInfoLines.fileRow(currentUrl, currentSourceLabel)\n        )")
        )
        val build = mpv.substringAfter("private fun buildInfoPanel() {")
            .substringBefore("\n    private fun panelSession()")
        assertTrue(
            "MPV's video, playback, audio and subtitle rows are localized",
            build.contains("report?.let { MpvInfoLines.videoBlock(it) } ?: WAITING_FOR_FILE") &&
                build.contains("report?.let { MpvInfoLines.playbackBlock(it, session) } ?: WAITING_FOR_FILE") &&
                build.contains("report?.let { MpvInfoLines.audioBlock(it) } ?: WAITING_FOR_FILE") &&
                build.split("PlayerInfoUi.localizeBlock(").size - 1 >= 5
        )
    }

    @Test
    fun `the formatters and the diagnostics paste stay English`() {
        val stats = read("PlayerInfoStats.kt")
        val lines = read("MpvInfoLines.kt")
        assertFalse("PlayerInfoStats has no Android/UI localizer", stats.contains("PlayerInfoUi"))
        assertFalse("MpvInfoLines has no Android/UI localizer", lines.contains("PlayerInfoUi"))
        val mpv = read("MpvPlayerActivity.kt")
        val diagnostics = mpv.substringAfter("internal fun diagnosticsText(): String =")
            .substringBefore("\n")
        assertFalse(
            "diagnosticsText stays the English engine report",
            diagnostics.contains("PlayerInfoUi")
        )
        assertTrue(
            "diagnosticsText still names the English waiting line",
            mpv.contains("private const val WAITING_FOR_FILE = \"Waiting for the file to open\"")
        )
    }

    private fun read(name: String): String {
        val root = File(
            System.getProperty("user.dir") ?: "."
        ).absoluteFile.let { start ->
            generateSequence(start) { it.parentFile }.firstOrNull { dir ->
                listOf("", "app/").any { File(dir, "${it}src/main/java").isDirectory }
            } ?: error("src/main/java not found")
        }
        val prefix = if (File(root, "src/main/java").isDirectory) "" else "app/"
        val file = File(root, "${prefix}src/main/java/com/kennyb1201/kbstream/ui/player/$name")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }
}
