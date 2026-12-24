package com.kennyb1201.kbstream.data.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G1: playback speed is profile-scoped, so it survives episode/title changes
 * within the profile and resets only by user action or a profile switch. The
 * ends-at estimate accounts for speed and stops advancing while paused.
 */
class PerTitleSpeedContractTest {

    @Test
    fun `speed lives in the profile prefs, not the per-title blob`() {
        val prefs = read("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        assertTrue(
            "playback speed is a profile-scoped AppPreferences key",
            prefs.contains("KEY_PLAYBACK_SPEED = \"player_playback_speed\"") &&
                prefs.contains("fun getPlaybackSpeed(context: Context): Float") &&
                prefs.contains("fun setPlaybackSpeed(context: Context, speed: Float)") &&
                prefs.contains("prefs(context).edit().putFloat(KEY_PLAYBACK_SPEED, speed)")
        )
        val titlePrefs = read("com/kennyb1201/kbstream/data/player/PlayerTitlePrefs.kt")
        assertFalse(
            "speed must not reset with a new show's per-title prefs",
            titlePrefs.contains("playbackSpeed")
        )
        val bridge = read("com/kennyb1201/kbstream/ui/player/PlayerTrackBridge.kt")
        assertFalse(
            "track writes do not carry a per-title speed",
            bridge.contains("playbackSpeed")
        )
    }

    @Test
    fun `both engines restore and write the profile speed`() {
        val native = read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(
            "the main player restores the profile speed when no handoff carries one",
            native.contains("val handoffPlaybackSpeed = intent.getFloatExtra(EXTRA_PLAYBACK_SPEED, -1f)") &&
                native.contains("?: AppPreferences.getPlaybackSpeed(this)")
        )
        assertTrue(
            "choosing a speed writes the profile pref",
            native.contains("AppPreferences.setPlaybackSpeed(this, speed)")
        )
        val mpv = read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        assertTrue(
            "MPV restores the profile speed after the handoff check",
            mpv.contains("playbackSpeed = handoffPlaybackSpeed\n            ?: AppPreferences.getPlaybackSpeed(this)")
        )
        assertTrue(
            "MPV's speed picker writes the profile pref through its single writer",
            mpv.substringAfter("internal fun chooseSpeed(speed: Float) {")
                .substringBefore("\n    }")
                .contains("AppPreferences.setPlaybackSpeed(this, speed)")
        )
    }

    @Test
    fun `the ends-at estimate accounts for speed and pause and has one calculation`() {
        val chrome = read("com/kennyb1201/kbstream/ui/player/PlayerChrome.kt")
        assertTrue(
            "speed and pause feed the one estimator",
            chrome.contains("internal class EndsAtEstimator") &&
                chrome.contains("(durationMs - positionMs).coerceAtLeast(0L) / effectiveSpeed") &&
                chrome.contains("if (!playing && !lastPlaying && !changed)") &&
                chrome.contains("host.chromePlaybackSpeed()")
        )
        val native = read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(
            "the main player uses the same estimator with speed and play state",
            native.contains("val endsAtWallMs = endsAtEstimator.estimate(") &&
                native.contains("playing = exoPlayer?.playWhenReady == true") &&
                native.contains("speed = playbackSpeed")
        )
        val mpv = read("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        assertTrue(
            "MPV reports its current speed to the shared chrome",
            mpv.contains("override fun chromePlaybackSpeed(): Float = playbackSpeed")
        )
    }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }
}
