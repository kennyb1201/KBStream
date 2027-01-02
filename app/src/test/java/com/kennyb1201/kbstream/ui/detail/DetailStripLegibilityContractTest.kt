package com.kennyb1201.kbstream.ui.detail

import java.io.File
import kotlin.math.pow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail tab strip legibility batches A/B/C (Kenny 2027-01-01).
 *
 * The Details/Media/Episodes strip used to sit on a transparent pill with the
 * dim KBTextLo label, so bright backdrops washed both unselected tabs and tags
 * out. Every unselected plate now carries KBPillSurface, KBTextHi at 85% and
 * the neutral KBHairline; selected stays raised with the accent border. Phone
 * TouchChoiceChip and TouchLinkChip follow the same legibility floor.
 */
class DetailStripLegibilityContractTest {

    private fun root(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            if (File(dir, "src/main/java").isDirectory) return dir.parentFile ?: dir
            dir = dir.parentFile
        }
        error("project root not found")
    }

    private fun source(relative: String): String {
        val file = listOf(
            File(root(), "app/src/main/java/$relative"),
            File(root(), "src/main/java/$relative")
        ).firstOrNull { it.isFile } ?: error("source missing: $relative")
        return file.readText()
    }

    private val screen by lazy { source("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt") }
    private val touch by lazy { source("com/kennyb1201/kbstream/ui/components/touch/TouchChips.kt") }
    private val theme by lazy { source("com/kennyb1201/kbstream/ui/theme/Theme.kt") }
    private val phoneDetail by lazy { source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt") }
    private val phoneSearch by lazy { source("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt") }

    private val tabPill by lazy {
        screen.substringAfter("private fun DetailTabPill(").substringBefore("private fun BackdropOverlay(")
    }
    private val genreChip by lazy {
        screen.substringAfter("private fun GenreChip(").substringBefore("private fun GenreChipUnresolved(")
    }
    private val genreUnresolved by lazy {
        screen.substringAfter("private fun GenreChipUnresolved(").substringBefore("private fun KeywordChip(")
    }
    private val keywordChip by lazy {
        screen.substringAfter("private fun KeywordChip(").substringBefore("private fun EpisodesStatusMessage(")
    }
    private val choiceChip by lazy {
        touch.substringAfter("fun TouchChoiceChip(").substringBefore("fun TouchLinkChip(")
    }
    private val linkChip by lazy {
        touch.substringAfter("fun TouchLinkChip(").substringBefore("fun StudioChip(")
    }

    @Test
    fun `batch A unselected tab pill uses the plate hairline and 85 percent label`() {
        assertTrue(
            "unselected tab sits on KBPillSurface",
            tabPill.contains("containerColor = if (selected) KBSurfaceRaised else KBPillSurface")
        )
        assertFalse(
            "the old transparent unselected tab is gone",
            tabPill.contains("else Color.Transparent")
        )
        assertTrue(
            "unselected tab content is KBTextHi at 85 percent",
            tabPill.contains("contentColor = if (selected) KBTextHi else KBTextHi.copy(alpha = 0.85f)")
        )
        assertTrue(
            "unselected tab label is KBTextHi at 85 percent",
            tabPill.contains("color = if (selected) KBTextHi else KBTextHi.copy(alpha = 0.85f)")
        )
        assertTrue(
            "unselected tab label stays Medium and selected stays Bold",
            tabPill.contains("fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium")
        )
        assertTrue(
            "selected keeps the accent border",
            tabPill.contains("if (selected) KBAccent.copy(alpha = 0.7f)")
        )
        assertTrue(
            "unselected uses the KBHairline",
            tabPill.contains("else KBHairline")
        )
        assertFalse(
            "the faded low-alpha border is gone",
            tabPill.contains("KBTextLo.copy(alpha = 0.25f)")
        )
    }

    @Test
    fun `batch A keyword and unresolved chips share the same plate`() {
        assertTrue(genreChip.contains("containerColor = KBPillSurface"))
        assertTrue(genreChip.contains("contentColor = KBTextHi"))
        assertTrue(genreChip.contains("KBHairline"))
        assertTrue(genreChip.contains("FontWeight.Medium"))

        assertTrue(keywordChip.contains("containerColor = KBPillSurface"))
        assertTrue(keywordChip.contains("contentColor = KBTextHi.copy(alpha = 0.85f)"))
        assertTrue(keywordChip.contains("KBHairline"))
        assertTrue(keywordChip.contains("FontWeight.Medium"))
        assertFalse(keywordChip.contains("Color.Transparent"))
        assertFalse(keywordChip.contains("contentColor = KBTextLo"))

        assertTrue(genreUnresolved.contains("containerColor = KBPillSurface"))
        assertTrue(genreUnresolved.contains("contentColor = KBTextHi.copy(alpha = 0.85f)"))
        assertTrue(genreUnresolved.contains("KBHairline"))
        assertFalse(genreUnresolved.contains("KBSurface.copy(alpha = 0.55f)"))
    }

    @Test
    fun `batch B and phone parity keep opaque unselected choice chips and link chips`() {
        assertTrue(choiceChip.contains("color = if (selected) KBSelectedFill else KBSurface"))
        assertTrue(choiceChip.contains("contentColor = if (selected) KBAccentText else KBTextHi.copy(alpha = 0.85f)"))
        assertTrue(
            "unselected choice chip carries the AMOLED-visible hairline",
            choiceChip.contains("border = if (selected) BorderStroke(1.dp, KBSelectedBorder) else BorderStroke(1.dp, KBHairline)")
        )
        assertFalse(choiceChip.contains("Color.Transparent"))

        assertTrue(linkChip.contains("color = KBPillSurface"))
        assertTrue(linkChip.contains("contentColor = if (emphasized) KBTextHi else KBTextHi.copy(alpha = 0.85f)"))
        assertTrue(linkChip.contains("border = BorderStroke(1.dp, KBHairline)"))
        assertFalse("touch link chip has no transparent outline variant", linkChip.contains("Color.Transparent"))
        assertFalse("touch link chip has no faded surface copy", linkChip.contains("KBSurface.copy(alpha = 0.55f)"))

        assertTrue("season/media/search callers use TouchChoiceChip", phoneDetail.contains("TouchChoiceChip("))
        assertTrue(phoneSearch.contains("TouchChoiceChip("))
        assertTrue("phone genres use TouchLinkChip", phoneDetail.contains("TouchLinkChip("))
        assertTrue("phone keywords use TouchLinkChip emphasized false", phoneDetail.contains("emphasized = false"))
    }

    @Test
    fun `batch C focused ring geometry scroll and AMOLED hairline stay unchanged`() {
        assertTrue(tabPill.contains("focusedScale = KBFocusChip"))
        assertTrue(tabPill.contains("pressedScale = KBFocusPressed"))
        assertTrue(tabPill.contains("focusedBorder = pillFocusedBorder"))
        assertTrue(tabPill.contains("KBFocusBorder"))
        assertTrue(tabPill.contains("KBFocusGlowSmall"))
        assertTrue(tabPill.contains("focusedContainerColor = KBSurfaceRaised"))
        assertTrue(tabPill.contains("focusedContentColor = KBAccentText"))
        assertTrue(
            "long localized labels scroll",
            screen.contains("private fun DetailTabStrip(") &&
                screen.substringAfter("private fun DetailTabStrip(")
                    .substringBefore("private fun DetailTabPill(")
                    .contains("horizontalScroll(rememberScrollState())")
        )
        assertTrue(
            "the neutral hairline token stays the shared AMOLED-visible line",
            theme.contains("val KBHairline: Color get() = KBTextLo.copy(alpha = 0.18f)")
        )
        assertTrue(
            "the pill plate token stays the shared plate",
            theme.contains("val KBPillSurface: Color get() = KBSurfaceRaised.copy(alpha = 0.82f)")
        )
    }

    @Test
    fun `batch C bright white sky dark and AMOLED fixtures clear 4_5 contrast`() {
        val plateAlpha = 0.82
        val labelAlpha = 0.85
        val raisedDefault = 0x1D2530
        val raisedAmoled = 0x0D1117
        val textHi = 0xF3EFE4
        listOf(
            "bright white" to 0xFFFFFF,
            "bright sky" to 0x87CEEB,
            "dark" to 0x0A0E14
        ).forEach { (name, backdrop) ->
            val plate = composite(raisedDefault, backdrop, plateAlpha)
            val label = composite(textHi, toRgbInt(plate), labelAlpha)
            assertTrue(
                "$name unselected label contrast ${contrast(plate, label)} must clear 4.5",
                contrast(plate, label) >= 4.5
            )
        }
        val blackPlate = composite(raisedAmoled, 0x000000, plateAlpha)
        val blackLabel = composite(textHi, toRgbInt(blackPlate), labelAlpha)
        assertTrue(
            "AMOLED unselected label contrast ${contrast(blackPlate, blackLabel)} must clear 4.5",
            contrast(blackPlate, blackLabel) >= 4.5
        )
    }

    private data class Rgb(val r: Double, val g: Double, val b: Double)

    private fun composite(fg: Int, bg: Int, alpha: Double): Rgb {
        val fr = ((fg shr 16) and 0xFF) / 255.0
        val fgc = ((fg shr 8) and 0xFF) / 255.0
        val fb = (fg and 0xFF) / 255.0
        val br = ((bg shr 16) and 0xFF) / 255.0
        val bgc = ((bg shr 8) and 0xFF) / 255.0
        val bb = (bg and 0xFF) / 255.0
        return Rgb(
            fr * alpha + br * (1.0 - alpha),
            fgc * alpha + bgc * (1.0 - alpha),
            fb * alpha + bb * (1.0 - alpha)
        )
    }

    private fun toRgbInt(rgb: Rgb): Int {
        val r = (rgb.r * 255.0).toInt().coerceIn(0, 255)
        val g = (rgb.g * 255.0).toInt().coerceIn(0, 255)
        val b = (rgb.b * 255.0).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun contrast(a: Rgb, b: Rgb): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun luminance(rgb: Rgb): Double {
        fun channel(c: Double): Double =
            if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(rgb.r) + 0.7152 * channel(rgb.g) + 0.0722 * channel(rgb.b)
    }
}
