package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero's two scrims are bounded to the part of the hero they paint
 * (spec 2026-12-08, F4).
 *
 * Both started as full-hero layers whose gradient went fully transparent partway
 * across: the left scrim past 36% of the width, the bottom seam down to 55% of
 * the height. A transparent stop is still blended - the layer covers the pixels
 * and the GPU composites it - so each frame the hero repainted (a backdrop
 * cross-fade, an inline trailer) paid for pixels nobody could see.
 *
 * The fix is geometric and the pixels are unchanged: the layer now covers only
 * the painted strip, and the stops are the same stops rescaled into it. This
 * test pins that shape so a later tweak cannot quietly put the full-size layer
 * back without also revisiting the stops.
 */
class HeroScrimOverdrawContractTest {

    @Test
    fun `the left scrim paints only the strip its gradient uses`() {
        val home = home()
        val box = home.substringAfter("// Overdraw (spec 2026-12-08, F4): this scrim is transparent")
            .substringBefore("// Bottom seam gradient")
        assertTrue(
            "the layer is the scrim's own width, not the whole hero",
            box.contains(".fillMaxWidth(HERO_LEFT_SCRIM_WIDTH)")
        )
        assertTrue(
            "and it still spans the full height, anchored left",
            box.contains(".fillMaxHeight()") && box.contains(".align(Alignment.CenterStart)")
        )
        assertTrue(
            "stops are rescaled into 0..0.36, so the last one is transparent at the edge",
            box.contains("0.000f to Color.Black.copy(alpha = 1.00f)") &&
                box.contains("0.889f to Color.Black.copy(alpha = 0.04f)") &&
                box.contains("1.000f to Color.Transparent")
        )
        assertTrue(
            "and the width is named once, as a constant",
            home.contains("private const val HERO_LEFT_SCRIM_WIDTH = 0.36f")
        )
    }

    @Test
    fun `the bottom seam starts where its ramp starts`() {
        val home = home()
        val box = home.substringAfter("// Overdraw (spec 2026-12-08, F4): the ramp is fully transparent")
            .substringBefore("// The copy moves on the same clock")
        assertTrue(
            "the layer is the bottom (1 - start) of the hero, not all of it",
            box.contains(".fillMaxHeight(1f - HERO_SEAM_START)") &&
                box.contains(".align(Alignment.BottomCenter)")
        )
        assertTrue(
            "stops are rescaled into that box (y' = (y - 0.45) / 0.55)",
            box.contains("0.000f to Color.Transparent") &&
                box.contains("0.309f to Color.Black.copy(alpha = .04f)") &&
                box.contains("0.927f to Color.Black.copy(alpha = .78f)") &&
                box.contains("1.000f to Color.Black.copy(alpha = 1.00f)")
        )
        assertTrue(
            "and the start is named once, as a constant",
            home.contains("private const val HERO_SEAM_START = 0.45f")
        )
    }

    private fun home(): String {
        val file = File(findSourceRoot(), "com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("could not find src/main/java")
    }
}
