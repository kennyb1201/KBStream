package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch L (fifth sweep, finish partials): the remote key matrix and PiP
 * transport actions. Hardware matrix pass is on CI/hardware; this pins the
 * wiring and the enter-only-when-playing rule.
 */
class BatchLRemoteKeyContractTest {

    @Test
    fun `pip entry is enter-only-when-playing and carries actions plus title`() {
        val pip = read("ui/player/PipSupport.kt")
        assertTrue(pip.contains("if (!playing) return false"))
        assertTrue(pip.contains("setActions(actions)"))
        assertTrue(pip.contains("setTitle(title)"))
        assertTrue(pip.contains("RemoteAction("))
        assertTrue(pip.contains("registerPipActionReceiver"))
        assertTrue(pip.contains("PIP_ACTION_PLAY_PAUSE"))
        assertTrue(pip.contains("PIP_ACTION_NEXT"))
        assertTrue(pip.contains("PIP_ACTION_SKIP_INTRO"))
        assertTrue(pip.contains("PIP_ACTION_SEEK_BACK"))
        assertTrue(pip.contains("PIP_ACTION_SEEK_FORWARD"))
        assertTrue(pip.contains("PIP_SEEK_STEP_MS = 10_000L"))
        // PiP transport is wired into both in-app engines.
        listOf(
            "ui/player/NativePlayerActivity.kt",
            "ui/player/MpvPlayerActivity.kt"
        ).forEach { path ->
            val source = read(path)
            assertTrue("$path must build PiP actions", source.contains("pipRemoteActions("))
            assertTrue("$path must receive PiP actions", source.contains("registerPipActionReceiver(this)"))
            assertTrue("$path must handle PiP actions", source.contains("onPipAction(action)"))
            assertTrue("$path must pass playing state", source.contains("playing = playing"))
        }
        // MPV passes its actual decoded video size, not the 16:9 default.
        val mpv = read("ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("videoWidth = surface?.videoWidth() ?: 0"))
        assertTrue(mpv.contains("videoHeight = surface?.videoHeight() ?: 0"))
        val mpvView = read("ui/player/MpvPlayerView.kt")
        assertTrue(mpvView.contains("fun videoWidth(): Int"))
        assertTrue(mpvView.contains("fun videoHeight(): Int"))
    }

    @Test
    fun `the key matrix is wired across browse guide and both players`() {
        val browse = read("MainActivity.kt")
        assertTrue(browse.contains("KeyEvent.KEYCODE_SEARCH"))
        val card = read("ui/components/KBCard.kt")
        assertTrue(card.contains("KeyEvent.KEYCODE_MENU"))
        assertTrue(card.contains("onLongClick()"))
        val guide = read("ui/iptv/GuideScreen.kt")
        assertTrue(guide.contains("KeyEvent.KEYCODE_SEARCH"))
        assertTrue(guide.contains("KeyEvent.KEYCODE_PROG_YELLOW"))

        val native = read("ui/player/NativePlayerActivity.kt")
        assertTrue(native.contains("KeyEvent.KEYCODE_MENU"))
        assertTrue(native.contains("KeyEvent.KEYCODE_GUIDE"))
        assertTrue(native.contains("KeyEvent.KEYCODE_INFO"))
        assertTrue(native.contains("KeyEvent.KEYCODE_CHANNEL_UP"))
        assertTrue(native.contains("KeyEvent.KEYCODE_CHANNEL_DOWN"))
        assertTrue(native.contains("ChannelNumberEntry.digitFor"))

        val mpv = read("ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("KeyEvent.KEYCODE_MENU"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_GUIDE"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_INFO"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_CHANNEL_UP"))
        assertTrue(mpv.contains("KeyEvent.KEYCODE_CHANNEL_DOWN"))

        // Unassigned colour keys stay unassigned: no dead keys, no toast.
        // Scan one file at a time so the whole source tree never has to fit
        // in one string in the test JVM's heap.
        var red = false
        var green = false
        var blue = false
        var yellow = 0
        findSourceRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                if (text.contains("KEYCODE_PROG_RED")) red = true
                if (text.contains("KEYCODE_PROG_GREEN")) green = true
                if (text.contains("KEYCODE_PROG_BLUE")) blue = true
                yellow += Regex("KEYCODE_PROG_YELLOW").findAll(text).count()
            }
        assertFalse(red)
        assertFalse(green)
        assertFalse(blue)
        assertEquals(0, yellow - 1)
    }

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
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
