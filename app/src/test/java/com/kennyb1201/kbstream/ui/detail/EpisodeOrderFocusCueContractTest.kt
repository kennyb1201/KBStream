package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The episode-order chips' four visual states and TV/phone split (spec
 * 2026-12-17, F3).
 *
 * The field report was "hard to tell when focus is on the episode order": the
 * old chip changed only its border from 1dp to 2dp, so focused-unselected and
 * unfocused-selected were nearly identical. These source assertions pin the
 * four distinct treatments, the fixed-size 1dp base + 2dp focus overlay, the
 * shared small-chip glow, and the phone gate that keeps touch appearance
 * unchanged.
 */
class EpisodeOrderFocusCueContractTest {

    private val section: String by lazy {
        normalized(stripComments(read("ui/detail/EpisodeOrderSection.kt")))
    }
    private val chip: String by lazy {
        val start = section.indexOf("@Composable private fun OrderChip(")
        assertTrue("OrderChip composable missing", start >= 0)
        section.substring(start)
    }
    private val mobile: String by lazy {
        normalized(stripComments(read("ui/mobile/DetailScreenMobile.kt")))
    }

    @Test
    fun `the chip is a pill with wash, border and a focus ring`() {
        assertTrue(
            "focus is gated behind the TV form-factor cue",
            chip.contains("val showFocus = focused && focusCues")
        )
        assertTrue(
            "selected uses the shared wash + border and accent text",
            chip.contains("if (selected) KBSelectedFill else KBPillSurface") &&
                chip.contains("if (selected) KBSelectedBorder else KBHairline") &&
                chip.contains("if (selected) KBAccentText else KBTextHi")
        )
        assertFalse(
            "the old solid-accent selector is gone",
            chip.contains("showFocus && selected -> KBAccent") ||
                chip.contains("showFocus && selected -> KBVoid")
        )
    }

    @Test
    fun `focus adds a 2dp pill ring and small glow without changing layout`() {
        assertTrue(
            "the base border is always 1dp on the pill, so no state changes size",
            chip.contains(".border(1.dp, borderColor, KBShapePill)") &&
                chip.contains("KBShapePill")
        )
        assertTrue(
            "focused adds the shared 2dp accent ring",
            chip.contains("Modifier.border(2.dp, KBAccent, KBShapePill)")
        )
        assertTrue(
            "glow uses the shared small-chip radius in the accent colour",
            chip.contains("shadowElevation = if (showFocus) KBFocusGlowSmall.toPx() else 0f") &&
                chip.contains("spotShadowColor = KBAccent") &&
                chip.contains("ambientShadowColor = KBAccent")
        )
        assertTrue(
            "focus is static (no scale animation), so reduced motion needs no special path",
            !chip.contains("animateFloatAsState") && !chip.contains("scaleX")
        )
        assertTrue(
            "chips stay clickable/focusable while busy",
            chip.contains("clickable(onClick = { if (enabled) onClick() })")
        )
    }

    @Test
    fun `phone keeps touch appearance and TV keeps its cues`() {
        assertTrue(
            "the shared section gates focus cues on the same signal as the attribution " +
                "line: TV passes attributionClickable = false, so focusCues defaults true; " +
                "phone leaves it true, so focusCues defaults false",
            section.contains("attributionClickable: Boolean = true") &&
                section.contains("focusCues: Boolean = !attributionClickable")
        )
        val mobileCall = mobile.substringAfter("EpisodeOrderSection(").substringBefore(")")
        assertFalse(
            "phone does not opt into TV focus cues or disable its tappable attribution",
            mobileCall.contains("focusCues = true") ||
                mobileCall.contains("attributionClickable = false")
        )
    }

    private fun read(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun stripComments(text: String): String =
        text
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\\n]*"), "")

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()
}
