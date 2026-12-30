package com.kennyb1201.kbstream.ui.theme

import androidx.compose.ui.graphics.toArgb
import com.kennyb1201.kbstream.ui.components.PosterEdge
import com.kennyb1201.kbstream.ui.components.proportionalPosterEdgeRadiusDp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance batches E and F: edge reach + Pill truth, and accent picker /
 * Dynamic / on-accent honesty. Source contracts match the style used by the
 * rest of the suite because the Android SDK is not present in every CI lane;
 * the pure contrast/radius helpers are exercised directly.
 */
class AppearanceBatchEFContractTest {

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

    private fun resource(relative: String): String {
        val base = root()
        val file = listOf(
            File(base, "app/src/main/res/$relative"),
            File(base, "src/main/res/$relative")
        ).firstOrNull { it.isFile }
        assertTrue("resource missing: $relative", file != null)
        return file!!.readText()
    }

    // ── E1: Pill copy truth ────────────────────────────────────────────────

    @Test
    fun `pill copy describes the 20dp soft corner and never claims fully rounded`() {
        listOf("values", "values-de", "values-es", "values-ja", "values-fr").forEach { values ->
            val xml = resource("$values/strings.xml")
            assertFalse("$values still claims fully rounded pill", xml.contains("fully rounded pill"))
            assertTrue(
                "$values poster edge copy missing 20dp soft corner",
                xml.contains("settings_the_corner_shape_of_every_poster_tile") &&
                    xml.contains("20")
            )
        }
        val edge = source("com/kennyb1201/kbstream/ui/components/PosterEdge.kt")
        assertTrue(edge.contains("PILL -> KBShapeSoftPill"))
        assertTrue(edge.contains("PILL -> KBCornerSoftPillDp.value"))
    }

    // ── E2: proportional radius for small thumbs ───────────────────────────

    @Test
    fun `small thumb radius scales with tile size and keeps card fraction`() {
        val card = 135f
        val thumb = 54f
        val pillThumb = proportionalPosterEdgeRadiusDp(PosterEdge.PILL, thumb, card)
        assertEquals(20f * (thumb / card), pillThumb, 0.001f)
        assertEquals(pillThumb / thumb, 20f / card, 0.0001f)
        assertEquals(20f, proportionalPosterEdgeRadiusDp(PosterEdge.PILL, card, card), 0.001f)
        assertEquals(12f * (thumb / card), proportionalPosterEdgeRadiusDp(PosterEdge.ROUNDED, thumb, card), 0.001f)
        assertEquals(0f, proportionalPosterEdgeRadiusDp(PosterEdge.STRAIGHT, thumb, card), 0.001f)

        val edge = source("com/kennyb1201/kbstream/ui/components/PosterEdge.kt")
        assertTrue(edge.contains("internal fun proportionalPosterEdgeRadiusDp("))
        assertTrue(edge.contains("internal class ProportionalPosterEdgeShape("))
        assertTrue(edge.contains("createOutline("))
        assertTrue(edge.contains("ProportionalPosterEdgeShape(edge, cardShortSideDp)"))
    }

    // ── E3: edge inherits named consumers ─────────────────────────────────

    @Test
    fun `named poster consumers take posterEdgeShape and stills stay deliberate 12dp`() {
        listOf(
            "com/kennyb1201/kbstream/ui/detail/SeasonPosterRow.kt",
            "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt",
            "com/kennyb1201/kbstream/ui/settings/StatsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/StatsScreenMobile.kt",
            "com/kennyb1201/kbstream/ui/bingecat/BingeCatPublicListsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/BingeCatPublicListsScreenMobile.kt"
        ).forEach { path ->
            assertTrue("$path must read posterEdgeShape()", source(path).contains("posterEdgeShape()"))
        }
        val mobileDetail = source("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
        assertTrue(
            "episode stills must remain a named deliberate 12dp exception",
            mobileDetail.contains("episode still", ignoreCase = true) &&
                mobileDetail.contains("12dp")
        )
    }

    // ── E4: Spotlight edge matches the card edge ──────────────────────────

    @Test
    fun `expanded spotlight uses posterEdgeShape for every edge value`() {
        val spotlight = source("com/kennyb1201/kbstream/ui/home/SpotlightPreview.kt")
        assertTrue(spotlight.contains("val panelShape = posterEdgeShape()"))
        assertTrue(spotlight.contains(".clip(panelShape)"))
        assertTrue(spotlight.contains(".border(1.dp, KBHairline, panelShape)"))
    }

    // ── E5: phone border honesty ──────────────────────────────────────────

    @Test
    fun `phone touch card border follows the setting with no duplicate hairline`() {
        val touchCard = source("com/kennyb1201/kbstream/ui/components/touch/TouchCard.kt")
        assertTrue(touchCard.contains("posterBorderModifier(shape)"))
        assertFalse("TouchCard must not add an unconditional hairline", touchCard.contains("KBHairline"))
        listOf(
            "com/kennyb1201/kbstream/ui/components/touch/TouchPosterCard.kt",
            "com/kennyb1201/kbstream/ui/components/touch/TouchLandscapeCard.kt"
        ).forEach { path ->
            val card = source(path)
            assertFalse("$path must not add a second poster border", card.contains("posterBorderModifier("))
        }
    }

    // ── F1: computed on-accent foreground ─────────────────────────────────

    @Test
    fun `filled accent foreground clears 45 to 1 for every palette and dark custom pick`() {
        val emerald = 0xFF35C56B.toInt()
        val brass = 0xFFE8A33D.toInt()
        assertEquals("Emerald filled paint stays on void", KB_ON_ACCENT_VOID_ARGB, onAccentColor(emerald))
        assertEquals("Brass filled paint stays on void", KB_ON_ACCENT_VOID_ARGB, onAccentColor(brass))

        KBAccentPalette.forEach { entry ->
            val accent = entry.color.toArgb()
            val fg = onAccentColor(accent)
            assertTrue(
                "${entry.nameRes} filled text below 4.5:1 (fg=${Integer.toHexString(fg)})",
                contrastRatio(fg, accent) >= KB_ON_ACCENT_MIN_CONTRAST - 0.01
            )
        }
        listOf(0xFFD2385A.toInt(), 0xFF050505.toInt(), 0xFF000000.toInt()).forEach { dark ->
            val fg = onAccentColor(dark)
            assertTrue(
                "dark accent filled text below 4.5:1",
                contrastRatio(fg, dark) >= KB_ON_ACCENT_MIN_CONTRAST - 0.01
            )
        }
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(theme.contains("val KBOnAccent: Color"))
        assertTrue(theme.contains("fun onAccentColor(accentArgb: Int): Int"))
        assertTrue(theme.contains("onPrimary = KBOnAccent"))
    }

    // ── F2: raw accent text sweep ─────────────────────────────────────────

    @Test
    fun `raw accent-as-text is gone and lifted token is used for palette text`() {
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(theme.contains("val KBAccentText: Color"))
        val palette = KBAccentPalette
        palette.forEach { entry ->
            val text = liftForContrast(entry.color.toArgb(), KB_ACCENT_TEXT_MIN_CONTRAST)
            assertTrue(
                "${entry.nameRes} lifted text below 4.5:1",
                minContrastAgainstSurfaces(text) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
            )
        }
        val guideGrid = source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
        assertTrue(
            "GuideGridView keeps only the decorative now-line raw accent",
            guideGrid.contains("color = KBAccent.copy(alpha = 0.9f)")
        )
        val settings = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(settings.contains("KBAccentText"))
        assertFalse(
            "Settings must not paint raw accent text on a filled surface",
            settings.contains("background(color = KBAccentText") ||
                settings.contains("background(KBAccentText")
        )
    }

    // ── F3: Dynamic lock ──────────────────────────────────────────────────

    @Test
    fun `dynamic color locks accent grid and custom sliders with a stated reason`() {
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            assertTrue("$name must read kbDynamicColorState", src.contains("val dynamicLocked = kbDynamicColorState.value"))
            assertTrue("$name must guard custom apply while locked", src.contains("if (dynamicLocked) return"))
            assertTrue(
                "$name must paint the lock reason resource",
                src.contains("R.string.settings_accent_dynamic_locked")
            )
            val xml = resource("values/strings.xml")
            assertTrue(
                "English lock reason copy stays available",
                xml.contains("Accent editing is locked while Dynamic color is on")
            )
        }
        assertTrue(tv.contains("if (!dynamicLocked && index != selectedIndex)"))
        assertTrue(mobile.contains("enabled = !dynamicLocked"))
        assertTrue(mobile.contains("if (!dynamicLocked && selectedIndex != index)"))
    }

    // ── F4: Dynamic per-device + support honesty ──────────────────────────

    @Test
    fun `dynamic color is device-local and disabled below API 31`() {
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        assertTrue(prefs.contains("KEY_DYNAMIC_COLOR"))
        assertTrue(prefs.contains("deviceBoolean(context, KEY_DYNAMIC_COLOR, false)"))
        assertTrue(prefs.contains("writeDevicePref(context, KEY_DYNAMIC_COLOR, enabled)"))
        val keySet = prefs.substringAfter("internal val DEVICE_PREF_KEYS").substringBefore(")")
        assertTrue("Dynamic must ride the device pref migration set", keySet.contains("KEY_DYNAMIC_COLOR"))

        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("val dynamicColorSupported = android.os.Build.VERSION.SDK_INT >="))
        assertTrue(mobile.contains("enabled = dynamicColorSupported"))
        assertTrue(mobile.contains("checked = dynamicColor && dynamicColorSupported"))
        assertTrue(
            "Dynamic state remembers per device, not per profile",
            mobile.contains("var dynamicColor by remember {\n        mutableStateOf(AppPreferences.getDynamicColor(context))\n    }")
        )
    }

    // ── F5: player chrome follows Dynamic ─────────────────────────────────

    @Test
    fun `player chrome retint walk runs under dynamic color with default brass index`() {
        val chrome = source("com/kennyb1201/kbstream/ui/player/PlayerChromeTheme.kt")
        val moved = chrome.substringAfter("internal fun chromeThemeMoved(context: Context): Boolean =")
            .substringBefore("/**")
        assertTrue(moved.contains("DynamicAccentRules.applies("))
        assertTrue(moved.contains("AppPreferences.getDynamicColor(context)"))
        assertTrue(chrome.contains("val accent = themeAccentColor(context)"))
    }

    // ── F6: picker live preview + hex + preview tiles ─────────────────────

    @Test
    fun `picker previews and hex readouts track the candidate before commit`() {
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("customAccentHexText(mixed.toArgb())"))
        assertTrue(mobile.contains(".background(mixed, KBShapePill)"))
        assertTrue(tv.contains("customAccentHexText(mixedColor())"))
        assertTrue(tv.contains("SubtitleStylePreview("))
        assertTrue(mobile.contains("SubtitleStylePreview("))
        assertTrue(tv.contains("PosterCaptionPreview("))
        assertTrue(mobile.contains("PosterCaptionPreview("))
        val preview = source("com/kennyb1201/kbstream/ui/settings/SubtitleStylePreview.kt")
        assertTrue(preview.contains("internal fun PosterCaptionPreview("))
    }

    // ── F7: slider focus/exit + swatch semantics + reseed ─────────────────

    @Test
    fun `tv sliders exit at bounds and no-op steps never write or switch custom`() {
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(tv.contains("onStep: (Int) -> Boolean"))
        assertTrue(tv.contains("if ((direction < 0 && fraction <= 0f) || (direction > 0 && fraction >= 1f))"))
        assertTrue(tv.contains("val next = (hue + steps * CUSTOM_ACCENT_HUE_STEP).coerceIn(0, 359)"))
        assertTrue(tv.contains("if (next == hue) false else {"))
        assertTrue(tv.contains("if (!dynamicLocked && index != selectedIndex)"))
        assertTrue(tv.contains("KBCard(onClick = { onSelect(index) }, shape = KBShapePill)"))
        assertTrue(tv.contains("KBSelectedFill"))
    }

    @Test
    fun `custom bars reseed on synced change on both surfaces`() {
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        listOf("TV" to tv, "phone" to mobile).forEach { (name, src) ->
            val picker = if (name == "TV") {
                src.substringAfter("private fun AccentColorPicker()")
            } else {
                src.substringAfter("private fun AccentColorPickerMobile()")
            }
            assertTrue(
                "$name picker must reseed bars from the live accent when the sync revision moves",
                picker.contains("LaunchedEffect(syncedRevision)") &&
                    picker.contains("val seeded = hsvFromArgb(KBAccent.toArgb())")
            )
        }
        assertTrue(mobile.contains("value = hue,") && mobile.contains("LaunchedEffect(syncedRevision)"))
    }
}
