package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch F4: error, loading/rebuffering, Up Next and skip-intro availability
 * announce through polite live regions, and the skip prompt's long-press has a
 * named TalkBack action.
 */
class PlayerLiveRegionContractTest {

    @Test
    fun `player state surfaces are polite live regions`() {
        listOf(
            "activity_player.xml" to listOf(
                "reconnecting_container",
                "error_container",
                "next_up_panel"
            ),
            "activity_mpv_player.xml" to listOf(
                "mpv_error",
                "mpv_next_up_panel"
            ),
            "player_chrome.xml" to listOf(
                "chrome_skip_intro"
            )
        ).forEach { (file, ids) ->
            val xml = read("res/layout/$file")
            ids.forEach { id ->
                assertTrue(
                    "$file: $id must be a polite live region",
                    xml.contains("@+id/$id")
                )
                val tag = xml.substringAfter("@+id/$id").substringBefore("/>")
                assertTrue(
                    "$file: $id must announce without stealing focus",
                    tag.contains("android:accessibilityLiveRegion=\"polite\"")
                )
            }
        }
    }

    @Test
    fun `the skip prompt exposes its long-press as a named accessibility action`() {
        val chrome = read("java/com/kennyb1201/kbstream/ui/player/PlayerChrome.kt")
        assertTrue(
            "the skip prompt declares the Wrong timing action",
            chrome.contains("AccessibilityNodeInfo.ACTION_LONG_CLICK") &&
                chrome.contains("player_wrong_timing_hide_for_this_episode") &&
                chrome.contains("host.performLongClick()")
        )
    }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source root not found for $relative")
    }
}
