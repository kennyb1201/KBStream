package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch MediaSession remainders: no private Exo in the service; active-engine bridge + MPV fence. */
class BatchMediaSessionRemaindersContractTest {

    @Test
    fun `service has no private ExoPlayer and reads the active engine bridge`() {
        val root = findMainRoot()
        val service = File(root, "ui/player/PlaybackLibraryService.kt").readText()
        assertFalse("service still builds its own ExoPlayer", service.contains("ExoPlayer.Builder"))
        assertTrue("service must read the active engine bridge", service.contains("PlaybackEngineBridge.snapshot()"))
        assertTrue("service session player comes from the bridge", service.contains("PlaybackEngineBridge.sessionPlayer(this)"))
        val bridge = File(root, "ui/player/PlaybackEngineBridge.kt").readText()
        assertTrue("Native publishes its active player", bridge.contains("attachNative(player: Player)"))
        assertTrue("MPV publishes metadata-only state", bridge.contains("attachMpv("))
        assertTrue("MPV gap is documented as a named remainder", bridge.contains("named remainder for Kenny"))
        val nativePlayer = File(root, "ui/player/NativePlayerActivity.kt").readText()
        assertTrue(nativePlayer.contains("PlaybackEngineBridge.attachNative(sessionPlayer)"))
        val mpv = File(root, "ui/player/MpvPlayerActivity.kt").readText()
        assertTrue(mpv.contains("PlaybackEngineBridge.attachMpv("))
    }

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
