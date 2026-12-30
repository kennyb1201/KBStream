package com.kennyb1201.kbstream.ui.theme

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance Batch I: TV ten-foot type, shared Inter components, large-text
 * marker/Spotlight parity, icon tokens, and complete preview tiles.
 */
class AppearanceBatchIContractTest {

    private fun root(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            if (File(dir, "src/main/java").isDirectory) return dir.parentFile ?: dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found walking up from " + System.getProperty("user.dir"))
    }

    private fun source(relative: String): String {
        val base = root()
        val file = listOf(
            File(base, "app/src/main/java/$relative"),
            File(base, "src/main/java/$relative")
        ).firstOrNull { it.isFile }
        assertTrue("source missing: $relative", file != null)
        return file!!.readText()
    }

    private fun compact(text: String): String = text.replace(Regex("\\s+"), " ")

    @Test
    fun `I1 TV type is bumped while the phone keeps its original scale`() {
        val theme = compact(source("com/kennyb1201/kbstream/ui/theme/Theme.kt"))
        listOf(
            "titleMedium = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, letterSpacing = 0.sp, lineHeight = 24.sp )",
            "titleSmall = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.sp, lineHeight = 22.sp )",
            "bodyLarge = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 18.sp, letterSpacing = 0.15.sp, lineHeight = 26.sp )",
            "bodyMedium = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, letterSpacing = 0.15.sp, lineHeight = 22.sp )",
            "bodySmall = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.15.sp, lineHeight = 18.sp )"
        ).forEach { slot -> assertTrue("TV ten-foot slot missing: $slot", theme.contains(slot)) }
        val phone = compact(source("com/kennyb1201/kbstream/ui/theme/Theme.kt"))
            .substringAfter("internal val KBPhoneTypography = Typography(")
            .substringBefore("object KBType")
        listOf(
            "bodyLarge = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, letterSpacing = 0.15.sp, lineHeight = 24.sp )",
            "bodyMedium = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, letterSpacing = 0.15.sp, lineHeight = 20.sp )",
            "bodySmall = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, letterSpacing = 0.15.sp, lineHeight = 16.sp )",
            "labelSmall = androidx.compose.ui.text.TextStyle( fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.sp, lineHeight = 14.sp )"
        ).forEach { slot -> assertTrue("phone scale changed: $slot", phone.contains(slot)) }
        val mobile = source("com/kennyb1201/kbstream/ui/theme/MobileTheme.kt")
        assertTrue("phone maps its own scale", mobile.contains("val tv = KBPhoneTypography"))
        assertFalse("dead railTitle token removed", source("com/kennyb1201/kbstream/ui/theme/Theme.kt").contains("val railTitle"))
    }

    @Test
    fun `I2 shared TV chips and badges use Inter tokens not the phone M3 theme`() {
        listOf(
            "com/kennyb1201/kbstream/ui/components/KBBadgePill.kt" to "KBType.badge",
            "com/kennyb1201/kbstream/ui/components/KBChoiceChip.kt" to "KBType.chip",
            "com/kennyb1201/kbstream/ui/components/KBReadoutPill.kt" to "KBType.readout",
            "com/kennyb1201/kbstream/ui/components/KBQrCode.kt" to "KBType.badge",
            "com/kennyb1201/kbstream/ui/components/PosterCard.kt" to "KBType.bodySmall",
            "com/kennyb1201/kbstream/ui/components/DrilldownTools.kt" to "KBType.chip"
        ).forEach { (path, token) ->
            val src = source(path)
            assertFalse("$path must not read the phone M3 theme", src.contains("androidx.compose.material3.MaterialTheme"))
            assertTrue("$path must use $token", src.contains(token))
        }
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        listOf("val badge = TextStyle(", "val chip = TextStyle(", "val readout = TextStyle(").forEach { token ->
            assertTrue("missing Inter token $token", theme.contains(token))
        }
        val kbType = compact(theme).substringAfter("object KBType").substringBefore("private val KBStreamShapes")
        assertTrue("tokens carry InterFamily", kbType.contains("fontFamily = InterFamily"))
    }

    @Test
    fun `I3 watched-check glyph tracks its disc independently of fontScale`() {
        val card = source("com/kennyb1201/kbstream/ui/components/PosterCard.kt")
        assertTrue(card.contains("val glyphSize = with(LocalDensity.current) { (diameter * (15f / 26f)).toSp() }"))
        assertTrue(card.contains("fontSize = glyphSize"))
        assertTrue(card.contains("lineHeight = glyphSize"))
        assertFalse("raw fontScaled .sp glyph is gone", card.contains("(diameter.value * (15f / 26f)).sp"))
        assertTrue(
            "eye icon keeps the same relative diameter",
            card.contains("modifier = Modifier.size(diameter * (15f / 26f))")
        )
    }

    @Test
    fun `I4 Spotlight panel height and synopsis budget scale with fontScale`() {
        val rules = source("com/kennyb1201/kbstream/ui/home/HomeLayoutRules.kt")
        assertTrue(rules.contains("fontScale: Float = 1f"))
        assertTrue(rules.contains("val textScale = fontScale.coerceAtLeast(1f)"))
        assertTrue(rules.contains("PANEL_INFO_FRACTION * textScale"))
        val preview = source("com/kennyb1201/kbstream/ui/home/SpotlightPreview.kt")
        assertTrue(preview.contains("fontScale = density.fontScale"))
        assertTrue(preview.contains("ceil(5f * density.fontScale.coerceAtLeast(1f)).toInt()"))
        assertTrue(preview.contains(".height(HeroLogoHeight * titleScale)"))
        assertFalse("fixed 5-line synopsis cap is gone", preview.contains("maxLines = 5"))
    }

    @Test
    fun `I5 icon tokens replace hardcoded icon sizes in appearance-adjacent chrome`() {
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(theme.contains("object KBIconSize"))
        listOf(
            "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/components/KBBadgePill.kt",
            "com/kennyb1201/kbstream/ui/components/KBReadoutPill.kt",
            "com/kennyb1201/kbstream/ui/components/KBChoiceChip.kt",
            "com/kennyb1201/kbstream/ui/components/KBQrCode.kt",
            "com/kennyb1201/kbstream/ui/components/PosterCard.kt",
            "com/kennyb1201/kbstream/ui/components/KBTextField.kt",
            "com/kennyb1201/kbstream/ui/components/KBStatusMessage.kt",
            "com/kennyb1201/kbstream/ui/components/PosterContextMenu.kt"
        ).forEach { path ->
            val src = source(path)
            assertFalse(
                "$path still has a parallel 16/18/20dp icon literal",
                Regex("\\.size\\((16|18|20)\\.dp\\)").containsMatchIn(src)
            )
        }
        val settings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(settings.contains("KBIconSize.md") && settings.contains("KBIconSize.lg"))
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("KBIconSize.md"))
    }

    @Test
    fun `I6 poster preview carries caption, size, border, edge and landscape candidate state`() {
        val preview = source("com/kennyb1201/kbstream/ui/settings/SubtitleStylePreview.kt")
        listOf(
            "posterSize: Int = 1",
            "posterBorder: Int = 1",
            "posterEdge: Int = 1",
            "landscape: Boolean = false",
            "PosterSize.fromPref(posterSize.toLong())",
            "PosterEdge.fromStored(posterEdge).shape()",
            "PosterBorder.fromStored(posterBorder)"
        ).forEach { token -> assertTrue("preview missing $token", preview.contains(token)) }
        listOf(
            "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        ).forEach { path ->
            val src = source(path)
            assertTrue("$path must pass posterSize to preview", src.contains("posterSize = posterSizeIdx") || src.contains("posterSize = posterSize"))
            assertTrue("$path must pass posterBorder to preview", src.contains("posterBorder = posterBorderIdx") || src.contains("posterBorder = posterBorder"))
            assertTrue("$path must pass posterEdge to preview", src.contains("posterEdge = posterEdgeIdx") || src.contains("posterEdge = posterEdge"))
            assertTrue("$path must pass landscape to preview", src.contains("landscape = landscapeCards || landscapePosters"))
            assertTrue("$path keeps subtitle preview", src.contains("SubtitleStylePreview("))
        }
    }
}
