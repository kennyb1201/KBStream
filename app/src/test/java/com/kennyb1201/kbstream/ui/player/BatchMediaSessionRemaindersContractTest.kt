package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G (MediaSession substance): one bridge, no private player, callers present. */
class BatchMediaSessionRemaindersContractTest {

    @Test
    fun `no private ExoPlayer exists outside the Native player construction`() {
        val root = findMainRoot()
        val playerDir = File(root, "ui/player")
        val builders = playerDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("ExoPlayer.Builder") }
            .map { it.name }
            .toList()
        assertEquals(listOf("NativePlayerActivity.kt"), builders)
        val service = File(root, "ui/player/PlaybackLibraryService.kt").readText()
        assertFalse(service.contains("ExoPlayer.Builder"))
        assertTrue(service.contains("PlaybackEngineBridge.activePlayer()"))
        assertFalse(File(playerDir, "PlaybackSessionPlayerFactory.kt").exists())
    }

    @Test
    fun `active engines feed the bridge through production callers`() {
        val root = findMainRoot()
        val bridge = File(root, "ui/player/PlaybackEngineBridge.kt").readText()
        val nativePlayer = File(root, "ui/player/NativePlayerActivity.kt").readText()
        val mpv = File(root, "ui/player/MpvPlayerActivity.kt").readText()
        assertTrue(nativePlayer.contains("PlaybackEngineBridge.attachNative(sessionPlayer)"))
        assertTrue(nativePlayer.contains("PlaybackEngineBridge.clear(PlaybackEngineBridge.Engine.NATIVE)"))
        listOf(
            "PlaybackEngineBridge.attachMpv(",
            "PlaybackEngineBridge.updateMpv(",
            "PlaybackEngineBridge.play()",
            "PlaybackEngineBridge.pause()",
            "PlaybackEngineBridge.seekTo(",
            "PlaybackEngineBridge.stop()",
            "PlaybackEngineBridge.clear(PlaybackEngineBridge.Engine.MPV)"
        ).forEach { call ->
            assertTrue("production caller missing: $call", mpv.contains(call))
        }
        listOf("fun play(", "fun pause(", "fun seekTo(", "fun stop(", "fun updateMpv(")
            .forEach { assertTrue("bridge method missing: $it", bridge.contains(it)) }
    }

    @Test
    fun `state and controls follow whichever fake engine is active`() {
        try {
            var calls = mutableListOf<String>()
            PlaybackEngineBridge.install(object : PlaybackEngineBridge.Binding {
                override val engine = PlaybackEngineBridge.Engine.NATIVE
                override fun snapshot() = PlaybackEngineBridge.Snapshot(
                    engine = engine,
                    title = "Native title",
                    subtitle = "S1 E1",
                    mediaId = "n:1",
                    playing = true,
                    positionMs = 1200L
                )
                override fun play(): Boolean = true.also { calls += "native:play" }
                override fun pause(): Boolean = true.also { calls += "native:pause" }
                override fun seekTo(positionMs: Long): Boolean =
                    true.also { calls += "native:seek:$positionMs" }
                override fun stop(): Boolean = true.also { calls += "native:stop" }
            })
            assertEquals("Native title", PlaybackEngineBridge.snapshot().title)
            assertEquals(true, PlaybackEngineBridge.snapshot().playing)
            assertEquals(1200L, PlaybackEngineBridge.snapshot().positionMs)
            assertTrue(PlaybackEngineBridge.play())
            assertTrue(PlaybackEngineBridge.pause())
            assertTrue(PlaybackEngineBridge.seekTo(5000L))
            assertTrue(PlaybackEngineBridge.stop())

            PlaybackEngineBridge.install(object : PlaybackEngineBridge.Binding {
                override val engine = PlaybackEngineBridge.Engine.MPV
                override fun snapshot() = PlaybackEngineBridge.Snapshot(
                    engine = engine,
                    title = "MPV title",
                    subtitle = "S1 E2",
                    mediaId = "m:2",
                    playing = true,
                    positionMs = 4200L
                )
                override fun play(): Boolean = true.also { calls += "mpv:play" }
                override fun pause(): Boolean = true.also { calls += "mpv:pause" }
                override fun seekTo(positionMs: Long): Boolean =
                    true.also { calls += "mpv:seek:$positionMs" }
                override fun stop(): Boolean = true.also { calls += "mpv:stop" }
            })
            assertEquals(PlaybackEngineBridge.Engine.MPV, PlaybackEngineBridge.snapshot().engine)
            assertEquals("MPV title", PlaybackEngineBridge.snapshot().title)
            assertEquals(true, PlaybackEngineBridge.snapshot().playing)
            assertEquals(4200L, PlaybackEngineBridge.snapshot().positionMs)
            PlaybackEngineBridge.play()
            PlaybackEngineBridge.pause()
            PlaybackEngineBridge.seekTo(9000L)
            PlaybackEngineBridge.stop()
            assertTrue(calls.contains("native:play") && calls.contains("native:seek:5000"))
            assertTrue(calls.contains("mpv:seek:9000") && calls.contains("mpv:stop"))

            PlaybackEngineBridge.clear(PlaybackEngineBridge.Engine.MPV)
            assertEquals(PlaybackEngineBridge.Engine.NONE, PlaybackEngineBridge.snapshot().engine)
        } finally {
            PlaybackEngineBridge.install(null)
        }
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
