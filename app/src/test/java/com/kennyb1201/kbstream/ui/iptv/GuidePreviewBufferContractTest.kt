package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** F12a: the guide preview uses a bounded LoadControl instead of the 50s default. */
class GuidePreviewBufferContractTest {

    @Test
    fun `the preview player has a small buffer and still starts fast`() {
        val source = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(source.contains("import androidx.media3.exoplayer.DefaultLoadControl"))
        assertTrue(source.contains(".setLoadControl("))
        assertTrue(source.contains(".setBufferDurationsMs("))
        assertTrue(source.contains("PREVIEW_MIN_BUFFER_MS = 2_000"))
        assertTrue(source.contains("PREVIEW_MAX_BUFFER_MS = 8_000"))
        assertTrue(source.contains("PREVIEW_BUFFER_FOR_PLAYBACK_MS = 500"))
        assertTrue(source.contains("PREVIEW_BUFFER_AFTER_REBUFFER_MS = 1_000"))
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
        throw AssertionError("source root missing for $path")
    }
}
