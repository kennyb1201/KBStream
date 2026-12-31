package com.kennyb1201.kbstream.data.memory

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fullscreen playback is the app's memory peak, so both engines release the
 * browsing caches on entry and restore the background browse warm-ups on exit
 * (Playback heap + churn, Batch A). The image-cache epoch tells Home to re-warm
 * the art it draws on resume, and the guide snapshot is re-warmed after the
 * player is destroyed.
 */
class PlayerOpenTrimContractTest {

    private val native by lazy { source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val mpv by lazy { source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt") }

    private fun onCreateOpening(source: String): String =
        source.substringAfter("override fun onCreate(")
            .substringBefore("setContentView(")

    @Test
    fun `both engines release browsing caches on fullscreen entry`() {
        listOf("exo" to native, "mpv" to mpv).forEach { (name, source) ->
            val opening = onCreateOpening(source)
            assertTrue(
                "$name: the bitmap cache must be released for the player's headroom",
                opening.contains("releaseImageMemoryCache") ||
                    opening.contains("com.kennyb1201.kbstream.data.memory.releaseImageMemoryCache")
            )
            assertTrue(
                "$name: and the browsing caches released with it",
                opening.contains("releaseBrowsingCaches")
            )
            assertTrue(
                "$name: the exit restores the browse warm-ups",
                source.contains("restoreBrowsingAfterPlayback")
            )
        }
    }

    private fun source(relative: String): String {
        val file = File(mainRootPath(), relative)
        if (!file.isFile) throw AssertionError("source missing: " + file.absolutePath)
        return file.readText()
    }

    private fun mainRootPath(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java")
                if (candidate.isDirectory) return candidate.absolutePath
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
