package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E4: the in-player SOURCES picker marks exactly one row, even when two rows
 * share the same URL, and the current index follows the picked stream rather
 * than the first URL match.
 */
class PlayerSourcePickerSelectionContractTest {

    @Test
    fun `both engines select the source picker row by index`() {
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt").forEach { name ->
            val source = read(name)
            assertTrue(
                "$name must mark only the current index selected",
                source.contains("isSelected = index == currentSourceIndex")
            )
            assertTrue(
                "$name must still build the source rows with their index",
                source.contains("sources.forEachIndexed { index, row ->")
            )
        }
    }

    @Test
    fun `the in-player filter bar has no search field and shows a focus ring on chips`() {
        val picker = read("PlayerSourcePicker.kt")
        assertTrue(
            "the in-player filter bar no longer carries a search field",
            !picker.contains("EditText") && !picker.contains("TextWatcher")
        )
        assertTrue(
            "filter chips repaint their background on focus",
            picker.contains("setOnFocusChangeListener { chip, hasFocus ->") &&
                picker.contains("pillChipBackground(context, selected = selected, focused = hasFocus)")
        )
    }

    @Test
    fun `the native player tracks the picked row by identity`() {
        val native = read("NativePlayerActivity.kt")
        assertTrue(
            "a picked stream must find its own row before falling back to the URL",
            native.contains(
                "currentSourceIndex = sources.indexOfFirst { it === stream }\n" +
                    "            .takeIf { it >= 0 } ?: sources.indexOfFirst { it.url == newUrl }"
            )
        )
    }

    private fun read(name: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/ui/player/$name"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $name")
    }
}
