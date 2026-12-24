package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E5: no focusable Next dead end on movies, and MPV holds auto-hide while
 * paused like Exo. C2.1: the shared settings row labels use string resources.
 */
class PlayerSettingsAndNextContractTest {

    @Test
    fun `a movie never gets an episode label or a Next stop`() {
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { engine ->
            val source = read(engine)
            val info = source.substringAfter("override fun chromeTitleInfo()")
                .substringBefore("override fun chromeSegment(")
            assertTrue(
                "$engine: a movie clears its episode label so Next is hidden",
                info.contains("if (parentType.equals(\"movie\", ignoreCase = true))")
            )
        }
        val native = read("NativePlayerActivity.kt")
        assertTrue(
            "the main player's manual Next visibility also excludes movies",
            native.contains(
                "if (!parentType.equals(\"movie\", ignoreCase = true) && season != null && episode != null)"
            )
        )
        val mpv = read("MpvPlayerActivity.kt")
        val gate = mpv.substringAfter("override fun chromeMayAutoHide(): Boolean")
            .substringBefore("override fun chromeIsPlaying()")
        assertTrue(
            "MPV holds the chrome while paused, matching Exo",
            gate.contains("if (!isLiveContent && surface?.isPaused() != false) return false")
        )
    }

    @Test
    fun `both settings panels localize their shared row labels`() {
        val mpv = read("MpvSettingsSection.kt")
        listOf(
            "R.string.player_aspect_ratio",
            "R.string.player_info_label_speed",
            "R.string.settings_network_buffer_2",
            "R.string.player_subtitles",
            "R.string.settings_downmix",
            "R.string.settings_dialogue_boost",
            "R.string.settings_night_mode",
            "R.string.settings_volume_boost_2"
        ).forEach { ref ->
            assertTrue("MPV settings panel uses $ref", mpv.contains(ref))
        }
        val native = read("PlayerPanelSection.kt")
        listOf(
            "R.string.player_subtitles",
            "R.string.settings_downmix",
            "R.string.settings_dialogue_boost",
            "R.string.settings_night_mode",
            "R.string.settings_volume_boost_2"
        ).forEach { ref ->
            assertTrue("Native settings panel uses $ref", native.contains(ref))
        }
    }

    private fun read(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/ui/player/$name"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $name")
    }
}
