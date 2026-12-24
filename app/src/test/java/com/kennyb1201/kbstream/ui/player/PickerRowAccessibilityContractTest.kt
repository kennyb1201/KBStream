package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.badges.StreamBadge
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch F5: picker badges are part of the row's TalkBack description, not
 * separate stops, so a source row speaks its name, badges/chips and selected
 * state as one stop.
 */
class PickerRowAccessibilityContractTest {

    @Test
    fun `a source row reads name, badges and chips in one sentence`() {
        val item = PickerItem(
            label = "Source A",
            isSelected = true,
            badges = listOf(StreamBadge(name = "4K"), StreamBadge(name = "HDR")),
            rating = 8.1,
            nowPlaying = true,
            date = "Nov 15",
            description = "Overview",
            onClick = {}
        )
        assertEquals(
            "Source A, 4K, HDR, TMDB 8.1, NOW PLAYING, Nov 15, Overview",
            pickerItemAccessibilityDescription(item, "8.1")
        )
    }

    @Test
    fun `blank badges and missing fields do not leave empty gaps`() {
        val item = PickerItem(
            label = "Track",
            badges = listOf(StreamBadge(name = "  ")),
            onClick = {}
        )
        assertEquals("Track", pickerItemAccessibilityDescription(item))
        assertEquals("Track", pickerItemAccessibilityDescription(item, ""))
    }

    @Test
    fun `badge chips are hidden from TalkBack while the row node carries the text`() {
        val source = read("PickerAdapter.kt")
        assertTrue(
            "the row binds its merged description",
            source.contains("pickerItemAccessibilityDescription(\n            holder.itemView.context,\n            item,\n            rating\n        )")
        )
        assertTrue(
            "badge chips are not separate accessibility stops",
            source.contains("holder.badges.importantForAccessibility =\n            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS")
        )
        assertTrue(
            "all row children fold into the row node",
            source.substringAfter("private fun bindAccessibility(")
                .substringBefore("retintPlayerChrome")
                .let { body ->
                    listOf(
                        "holder.label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO",
                        "holder.thumb.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO",
                        "holder.date.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO",
                        "holder.description.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO"
                    ).all(body::contains)
                }
        )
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
