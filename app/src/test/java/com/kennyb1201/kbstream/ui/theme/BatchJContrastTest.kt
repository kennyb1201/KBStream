package com.kennyb1201.kbstream.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch J: contrast floor, accent-as-text and a pinned per-site alpha allowlist.
 * Text-colour alpha uses are migrated to solid tokens; remaining alpha sites
 * are decorative shape roles only, each named and reasoned here.
 */
class BatchJContrastTest {

    @Test
    fun `contrast computation matches known WCAG pairs`() {
        assertEquals(21.0, contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(1.0, contrastRatio(0xFF123456.toInt(), 0xFF123456.toInt()), 0.001)
        assertEquals(0.0, relativeLuminance(0xFF000000.toInt()), 0.0001)
        assertEquals(1.0, relativeLuminance(0xFFFFFFFF.toInt()), 0.0001)
        val known = contrastRatio(0xFF767676.toInt(), 0xFFFFFFFF.toInt())
        assertTrue("known pair 4.54:1 (got $known)", abs(known - 4.54) < 0.02)
        assertEquals(
            "overloads agree on the same colours",
            contrastRatio(Color(0xFFD2385A), Color(0xFF141A24)),
            contrastRatio(0xFFD2385A.toInt(), 0xFF141A24.toInt()),
            0.0001
        )
    }

    @Test
    fun `every palette accent clears text and focus floors after lifting`() {
        KBAccentPalette.forEach { entry ->
            val argb = entry.color.toArgb()
            val text = liftForContrast(argb, KB_ACCENT_TEXT_MIN_CONTRAST)
            assertTrue(
                "${entry.nameRes} text variant below 4.5:1",
                minContrastAgainstSurfaces(text) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
            )
            val focus = liftForContrast(argb, KB_FOCUS_BORDER_MIN_CONTRAST)
            assertTrue(
                "${entry.nameRes} focus variant below 3:1",
                minContrastAgainstSurfaces(focus) >= KB_FOCUS_BORDER_MIN_CONTRAST - 0.02
            )
        }
        listOf(0xFFE8A33D.toInt(), 0xFF35C56B.toInt()).forEach { argb ->
            assertEquals(argb, liftForContrast(argb, KB_ACCENT_TEXT_MIN_CONTRAST))
        }
    }

    @Test
    fun `a near-black custom accent is lifted for text and focus but never replaced`() {
        val nearBlack = 0xFF050505.toInt()
        val text = readableAccentShade(nearBlack)
        assertNotEquals("near-black must be lifted for text", nearBlack, text)
        assertTrue(minContrastAgainstSurfaces(text) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02)
        val focus = liftForContrast(nearBlack, KB_FOCUS_BORDER_MIN_CONTRAST)
        assertTrue(minContrastAgainstSurfaces(focus) >= KB_FOCUS_BORDER_MIN_CONTRAST - 0.02)
        assertEquals(nearBlack, 0xFF050505.toInt())
        assertEquals(text, readableAccentShade(nearBlack))
        val ruby = 0xFFD2385A.toInt()
        assertTrue(minContrastAgainstSurfaces(ruby) < KB_ACCENT_TEXT_MIN_CONTRAST)
        assertTrue(minContrastAgainstSurfaces(readableAccentShade(ruby)) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02)
        // Batch C1: saturated custom red must stay red, never fall back to white.
        val red = 0xFFD90004.toInt()
        val liftedRed = readableAccentShade(red)
        assertNotEquals("saturated red text must not become white", 0xFFFFFFFF.toInt(), liftedRed)
        assertTrue(
            "lifted red must clear the text contrast floor",
            minContrastAgainstSurfaces(liftedRed) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
        )
        val r = (liftedRed shr 16) and 0xFF
        val g = (liftedRed shr 8) and 0xFF
        val b = liftedRed and 0xFF
        assertTrue("lifted red keeps a red-dominant hue (got ${Integer.toHexString(liftedRed)})", r > 200 && r > g && r > b)
    }

    @Test
    fun `theme tokens are getters and the focus ring uses the lifted token`() {
        val theme = read("ui/theme/Theme.kt")
        assertTrue(theme.contains("fun relativeLuminance(argb: Int): Double"))
        assertTrue(theme.contains("fun contrastRatio(a: Int, b: Int): Double"))
        assertTrue(theme.contains("val KBAccentText: Color\n    get() = Color(liftForContrast("))
        assertTrue(theme.contains("val KBAccentFocus: Color\n    get() = Color(liftForContrast("))
        assertTrue(theme.contains("BorderStroke(2.dp, KBAccentFocus)"))
    }

    @Test
    fun `the accent picker warns and offers a readable shade without recoloring silently`() {
        val tv = read("ui/settings/SettingsScreen.kt")
        assertTrue(tv.contains("minContrastAgainstSurfaces(mixedColor())"))
        assertTrue(tv.contains("readableAccentShade(mixedColor())"))
        assertTrue(tv.contains("R.string.settings_low_contrast_warning"))
        assertTrue(tv.contains("AppPreferences.setAccentPair(context, CUSTOM_ACCENT_INDEX, mixedColor())"))
        val mobile = read("ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("minContrastAgainstSurfaces(mixed.toArgb())"))
        assertTrue(mobile.contains("readableAccentShade(mixed.toArgb())"))
        assertTrue(mobile.contains("R.string.settings_low_contrast_warning"))
        assertTrue(
            mobile.contains("AppPreferences.setAccentPair(") &&
                mobile.contains("argbFromHsv(hue, saturation, brightness)")
        )
    }

    @Test
    fun `disabled button text uses the solid token and no small-text alpha colors remain`() {
        val button = read("ui/components/KBButton.kt")
        assertFalse(button.contains("KBTextLo.copy(alpha"))
        assertTrue(button.contains("contentColor = KBTextLo"))
        val root = findSourceRoot()
        val pattern = Regex("""color = KBTextLo\.copy\(alpha = 0\.[0-9]+f\)""")
        val found = LinkedHashMap<String, Int>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val count = pattern.findAll(file.readText()).count()
            if (count > 0) found[file.name] = count
        }
        assertEquals("only the unavailable badge plate may stay alpha-dimmed: $found", setOf("KBEpisodeTouch.kt"), found.keys)
    }

    @Test
    fun `alpha text uses match the pinned per-site allowlist with reasons`() {
        val allowlist = ALLOWED_ALPHA_SITES.trimIndent().lines()
            .filter { it.isNotBlank() }
            .associate { line -> line.substringBefore('|') to line.substringAfter('|') }
        assertEquals("pinned alpha site total", PINNED_ALLOWED_ALPHA_SITES, allowlist.size)
        assertTrue("every allowlisted site needs a reason", allowlist.values.all { it.isNotBlank() })
        val pattern = Regex("""KB(TextLo|TextHi)\.copy\(\s*alpha""")
        val found = LinkedHashMap<String, Int>()
        val root = findSourceRoot()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.relativeTo(root).path }
            .forEach { file ->
                val rel = file.relativeTo(root).invariantSeparatorsPath
                val count = pattern.findAll(file.readText()).count()
                (0 until count).forEach { index -> found["$rel#$index"] = 1 }
            }
        assertEquals("found alpha sites must equal pinned allowlist", PINNED_ALLOWED_ALPHA_SITES, found.size)
        assertEquals("unexpected alpha site (add only with a reason)", emptySet<String>(), found.keys - allowlist.keys)
        assertEquals("stale allowlist site", emptySet<String>(), allowlist.keys - found.keys)
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val PINNED_ALLOWED_ALPHA_SITES = 103

        val ALLOWED_ALPHA_SITES = """
MainActivity.kt#0|decorative border, no text
ui/addons/AddonsHomeManagerDialog.kt#0|decorative border, no text
ui/collection/CollectionScreen.kt#0|decorative border, no text
ui/components/GenreChipRow.kt#0|decorative shape/border, no text
ui/components/KBBadgePill.kt#0|decorative border, no text
ui/components/KBChoiceChip.kt#0|decorative shape/border, no text
ui/components/KBProgressBar.kt#0|decorative fill/track, no text
ui/components/KBSkeleton.kt#0|decorative border, no text
ui/components/KBSkeleton.kt#1|decorative border, no text
ui/components/KBStatusMessage.kt#0|decorative shape/border, no text
ui/components/KBSwitch.kt#0|decorative shape/border, no text
ui/components/KBSwitch.kt#1|decorative shape/border, no text
ui/components/KBSwitch.kt#2|decorative fill/track, no text
ui/components/KBTextField.kt#0|decorative shape/border, no text
ui/components/KBTextField.kt#1|decorative shape/border, no text
ui/components/LibraryPicker.kt#0|decorative border, no text
ui/components/PosterBorder.kt#0|decorative border, no text
ui/components/StudioChip.kt#0|decorative shape/border, no text
ui/components/VoiceSearch.kt#0|decorative border, no text
ui/components/touch/KBEpisodeTouch.kt#0|decorative shape/border, no text
ui/components/touch/MobileChrome.kt#0|decorative fill/track, no text
ui/components/touch/MobileChrome.kt#1|decorative border, no text
ui/components/touch/MobileScrollbar.kt#0|decorative scrollbar thumb, no text
ui/components/touch/MobileScrollbar.kt#1|decorative scrollbar thumb, no text
ui/components/touch/MobileScrollbar.kt#2|decorative scrollbar thumb, no text
ui/components/touch/TouchButton.kt#0|decorative shape/border, no text
ui/components/touch/TouchChips.kt#0|decorative border, no text
ui/components/touch/TouchChips.kt#1|legible unselected chip label over pill plate
ui/components/touch/TouchChips.kt#2|legible secondary link chip label over pill plate
ui/components/touch/TouchChips.kt#3|legible secondary link chip label over pill plate
ui/components/touch/TouchDialog.kt#0|decorative fill/track, no text
ui/components/touch/TouchDialog.kt#1|decorative shape/border, no text
ui/components/touch/TouchTextField.kt#0|decorative border, no text
ui/components/touch/TouchTextField.kt#1|decorative border, no text
ui/decade/DecadeScreen.kt#0|decorative shape/border, no text
ui/detail/DetailScreen.kt#0|decorative shape/border, no text
ui/detail/DetailScreen.kt#1|decorative shape/border, no text
ui/detail/DetailScreen.kt#2|decorative border, no text
ui/detail/DetailScreen.kt#3|decorative shape/border, no text
ui/detail/DetailScreen.kt#4|decorative shape/border, no text
ui/detail/DetailScreen.kt#5|legible unselected tab label over pill plate
ui/detail/DetailScreen.kt#6|legible unselected tab label over pill plate
ui/home/HomeScreen.kt#0|decorative border, no text
ui/home/HomeScreen.kt#1|decorative border, no text
ui/home/HomeScreen.kt#2|decorative border, no text
ui/home/HomeScreen.kt#3|decorative fill/track, no text
ui/home/HomeScreensaver.kt#0|provider attribution caption over art, secondary
ui/iptv/GuideGridView.kt#0|decorative shape/border, no text
ui/iptv/GuideGridView.kt#1|decorative guide tick, no text
ui/iptv/GuideGridView.kt#2|decorative shape/border, no text
ui/iptv/GuideGridView.kt#3|decorative border, no text
ui/iptv/GuideScreen.kt#0|decorative shape/border, no text
ui/iptv/GuideScreen.kt#1|decorative border, no text
ui/iptv/GuideScreen.kt#2|decorative shape/border, no text
ui/iptv/GuideScreen.kt#3|decorative border, no text
ui/iptv/GuideScreen.kt#4|decorative border, no text
ui/library/LibraryCalendarPane.kt#0|decorative shape/border, no text
ui/library/LibraryScreen.kt#0|decorative fill/track, no text
ui/library/LibraryScreen.kt#1|decorative shape/border, no text
ui/mobile/CatalogBuilderScreenMobile.kt#0|decorative shape/border, no text
ui/mobile/GuideGridMobileView.kt#0|decorative shape/border, no text
ui/mobile/GuideGridMobileView.kt#1|decorative guide tick, no text
ui/mobile/GuideGridMobileView.kt#2|decorative shape/border, no text
ui/mobile/GuideScreenMobile.kt#0|decorative border, no text
ui/mobile/GuideScreenMobile.kt#1|decorative fill/track, no text
ui/mobile/GuideScreenMobile.kt#2|decorative border, no text
ui/mobile/GuideScreenMobile.kt#3|decorative border, no text
ui/mobile/GuideScreenMobile.kt#4|decorative fill/track, no text
ui/mobile/GuideScreenMobile.kt#5|decorative border, no text
ui/mobile/GuideScreenMobile.kt#6|decorative border, no text
ui/mobile/HomeScreenMobile.kt#0|decorative fill/track, no text
ui/mobile/MobileBottomNav.kt#0|decorative border, no text
ui/mobile/MobileBottomNav.kt#1|decorative fill/track, no text
ui/mobile/MobileBottomNav.kt#2|decorative border, no text
ui/mobile/MobileBottomNav.kt#3|decorative fill/track, no text
ui/mobile/SportsHubScreenMobile.kt#0|decorative border, no text
ui/mobile/SportsHubScreenMobile.kt#1|decorative border, no text
ui/onboarding/OnboardingScreen.kt#0|decorative shape/border, no text
ui/onboarding/OnboardingScreen.kt#1|decorative border, no text
ui/onboarding/OnboardingScreen.kt#2|decorative border, no text
ui/profiles/ProfileEditScreen.kt#0|decorative shape/border, no text
ui/remote/RemoteScreen.kt#0|decorative shape/border, no text
ui/search/BrowseBrowser.kt#0|decorative fill/track, no text
ui/search/BrowseBrowser.kt#1|decorative shape/border, no text
ui/search/BrowseBrowser.kt#2|decorative border, no text
ui/search/SearchScreenPart2.kt#0|decorative shape/border, no text
ui/search/SearchScreenPart2.kt#1|decorative shape/border, no text
ui/search/SearchScreenPart2.kt#2|decorative border, no text
ui/search/SearchScreenPart2.kt#3|decorative border, no text
ui/settings/TorBoxCloudListDialog.kt#0|decorative shape/border, no text
ui/settings/TorBoxCloudListDialog.kt#1|decorative border, no text
ui/settings/TorBoxCloudListDialog.kt#2|decorative border, no text
ui/settings/TorBoxCloudListDialog.kt#3|decorative border, no text
ui/sports/SportsHubScreen.kt#0|decorative border, no text
ui/sports/SportsHubScreen.kt#1|decorative shape/border, no text
ui/sports/SportsHubScreen.kt#2|decorative border, no text
ui/sports/SportsHubScreen.kt#3|decorative shape/border, no text
ui/sports/SportsHubScreen.kt#4|decorative shape/border, no text
ui/sports/SportsHubScreen.kt#5|decorative border, no text
ui/streams/StreamsScreen.kt#0|decorative shape/border, no text
ui/theme/MobileTheme.kt#0|theme outline token, no text
ui/theme/MobileTheme.kt#1|theme outline token, no text
ui/theme/Theme.kt#0|KBHairline token definition, no text
        """.trimIndent()
    }
}
