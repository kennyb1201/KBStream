package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch L (fifth sweep): Captions and Audio Track remote keys reach both players' pickers. */
class BatchLFifthSweepContractTest {

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `captions and audio-track keys are wired in native and mpv players`() {
        val native = read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(native.contains("KeyEvent.KEYCODE_CAPTIONS -> {\n                if ((event?.repeatCount ?: 0) == 0) onChromeOpenSubtitlePicker()"))
        assertTrue(native.contains("KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {\n                if ((event?.repeatCount ?: 0) == 0) showPicker(PickerMode.AUDIO)"))
        val mpv = read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("KeyEvent.KEYCODE_CAPTIONS -> {\n                    showPicker(PickerMode.SUBTITLE)"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {\n                    showPicker(PickerMode.AUDIO)"))
    }
}
