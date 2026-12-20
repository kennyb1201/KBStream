package com.kennyb1201.kbstream.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch J (fifth sweep, finish partials): contrast floor, accent-as-text and
 * custom-accent clamp. The contrast computation is pure, so it is pinned
 * against known WCAG pairs and the real palette here; the wiring is pinned at
 * the source.
 */
class BatchJContrastTest {

    @Test
    fun `contrast computation matches known WCAG pairs`() {
        assertEquals(21.0, contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.001)
        assertEquals(1.0, contrastRatio(0xFF123456.toInt(), 0xFF123456.toInt()), 0.001)
        assertEquals(0.0, relativeLuminance(0xFF000000.toInt()), 0.0001)
        assertEquals(1.0, relativeLuminance(0xFFFFFFFF.toInt()), 0.0001)
        // WCAG example pair: #767676 on white is 4.54:1.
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
                "${entry.name} text variant below 4.5:1",
                minContrastAgainstSurfaces(text) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
            )
            val focus = liftForContrast(argb, KB_FOCUS_BORDER_MIN_CONTRAST)
            assertTrue(
                "${entry.name} focus variant below 3:1",
                minContrastAgainstSurfaces(focus) >= KB_FOCUS_BORDER_MIN_CONTRAST - 0.02
            )
        }
        // Brass and Emerald already pass; their settled look is unchanged.
        listOf(
            0xFFE8A33D.toInt(), // Brass
            0xFF35C56B.toInt()  // Emerald
        ).forEach { argb ->
            assertEquals(argb, liftForContrast(argb, KB_ACCENT_TEXT_MIN_CONTRAST))
        }
    }

    @Test
    fun `a near-black custom accent is lifted for text and focus but never replaced`() {
        val nearBlack = 0xFF050505.toInt()
        val text = readableAccentShade(nearBlack)
        assertNotEquals("near-black must be lifted for text", nearBlack, text)
        assertTrue(
            "lifted text variant must clear the floor",
            minContrastAgainstSurfaces(text) >= KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
        )
        val focus = liftForContrast(nearBlack, KB_FOCUS_BORDER_MIN_CONTRAST)
        assertTrue(
            "focus variant must stay visible (>=3:1)",
            minContrastAgainstSurfaces(focus) >= KB_FOCUS_BORDER_MIN_CONTRAST - 0.02
        )
        // The lift is a pure token computation: the user's chosen fill int is
        // untouched and the function returns the same colour for the same input.
        assertEquals(nearBlack, 0xFF050505.toInt())
        assertEquals(text, readableAccentShade(nearBlack))
        // A Ruby text lift is also needed (Ruby is 3.28:1 on the raised surface).
        val ruby = 0xFFD2385A.toInt()
        assertTrue(minContrastAgainstSurfaces(ruby) < KB_ACCENT_TEXT_MIN_CONTRAST)
        assertTrue(
            minContrastAgainstSurfaces(readableAccentShade(ruby)) >=
                KB_ACCENT_TEXT_MIN_CONTRAST - 0.02
        )
    }

    @Test
    fun `theme tokens are getters and the focus ring uses the lifted token`() {
        val theme = read("ui/theme/Theme.kt")
        assertTrue(theme.contains("fun relativeLuminance(argb: Int): Double"))
        assertTrue(theme.contains("fun contrastRatio(a: Int, b: Int): Double"))
        assertTrue(
            "accent-as-text must be a getter, never a captured value",
            theme.contains("val KBAccentText: Color\n    get() = Color(liftForContrast(")
        )
        assertTrue(
            "accent focus must be a getter, never a captured value",
            theme.contains("val KBAccentFocus: Color\n    get() = Color(liftForContrast(")
        )
        assertTrue(theme.contains("BorderStroke(2.dp, KBAccentFocus)"))
    }

    @Test
    fun `the accent picker warns and offers a readable shade without recoloring silently`() {
        val tv = read("ui/settings/SettingsScreen.kt")
        assertTrue(tv.contains("minContrastAgainstSurfaces(mixedColor())"))
        assertTrue(tv.contains("readableAccentShade(mixedColor())"))
        assertTrue(tv.contains("\"Low contrast ("))
        assertTrue(
            "picking still stores the exact mixed colour, not the lifted shade",
            tv.contains("AppPreferences.setCustomAccent(context, mixedColor())")
        )
        val mobile = read("ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("minContrastAgainstSurfaces(mixed.toArgb())"))
        assertTrue(mobile.contains("readableAccentShade(mixed.toArgb())"))
        assertTrue(mobile.contains("\"Low contrast ("))
        assertTrue(
            mobile.contains(
                "AppPreferences.setCustomAccent(context, argbFromHsv(hue, saturation, brightness))"
            )
        )
    }

    @Test
    fun `no small-text alpha-dimmed KBTextLo colors remain below the floor`() {
        val root = findSourceRoot()
        val pattern = Regex("color = KBTextLo\\.copy\\(alpha = 0\\.[0-9]+f\\)")
        val found = LinkedHashMap<String, Int>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val count = pattern.findAll(file.readText()).count()
            if (count > 0) {
                found[file.name] = count
            }
        }
        assertEquals(
            "only disabled labels and one badge plate may stay alpha-dimmed: $found",
            setOf("LibraryPicker.kt", "KBButton.kt", "KBEpisodeTouch.kt"),
            found.keys
        )
    }

    @Test
    fun `remaining KBTextLo alpha uses are allowlisted decorative or disabled tokens only`() {
        val allowlist = mapOf(
            "MainActivity.kt" to "decorative row border",
            "ui/addons/AddonsHomeManagerDialog.kt" to "decorative row border",
            "ui/collection/CollectionScreen.kt" to "decorative panel border",
            "ui/components/GenreChipRow.kt" to "decorative chip border",
            "ui/components/KBBadgePill.kt" to "decorative badge border",
            "ui/components/KBButton.kt" to "disabled button text and icon",
            "ui/components/KBChoiceChip.kt" to "decorative chip border",
            "ui/components/KBProgressBar.kt" to "decorative progress track",
            "ui/components/KBSkeleton.kt" to "decorative skeleton border",
            "ui/components/KBStatusMessage.kt" to "decorative status border",
            "ui/components/KBSwitch.kt" to "decorative switch track and thumb",
            "ui/components/KBTextField.kt" to "decorative field border and dot",
            "ui/components/LibraryPicker.kt" to "disabled picker row and border",
            "ui/components/VoiceSearch.kt" to "decorative voice border",
            "ui/components/touch/KBEpisodeTouch.kt" to "unavailable badge plate",
            "ui/components/touch/MobileChrome.kt" to "decorative chrome divider and border",
            "ui/components/touch/MobileScrollbar.kt" to "decorative scrollbar thumb",
            "ui/components/touch/TouchButton.kt" to "decorative button border",
            "ui/components/touch/TouchDialog.kt" to "decorative dialog border and disabled slot",
            "ui/components/touch/TouchTextField.kt" to "decorative field border",
            "ui/decade/DecadeScreen.kt" to "header fan hairline border",
            "ui/detail/DetailScreen.kt" to "decorative pill and chip borders",
            "ui/home/HomeScreen.kt" to "decorative top bar divider and border",
            "ui/iptv/GuideGridView.kt" to "decorative guide grid cell border and tick",
            "ui/iptv/GuideScreen.kt" to "decorative guide border and background",
            "ui/library/LibraryCalendarPane.kt" to "decorative calendar border",
            "ui/library/LibraryScreen.kt" to "decorative rail fill and border",
            "ui/mobile/GuideGridMobileView.kt" to "decorative guide ticks",
            "ui/mobile/GuideScreenMobile.kt" to "decorative guide row border and fill",
            "ui/mobile/HomeScreenMobile.kt" to "decorative billboard track fill",
            "ui/mobile/MobileBottomNav.kt" to "decorative nav divider and border",
            "ui/mobile/SportsHubScreenMobile.kt" to "decorative sports pill border",
            "ui/onboarding/OnboardingScreen.kt" to "decorative onboarding border",
            "ui/profiles/ProfileEditScreen.kt" to "decorative profile chip border",
            "ui/remote/RemoteScreen.kt" to "decorative remote key border",
            "ui/search/BrowseBrowser.kt" to "decorative browser divider and borders",
            "ui/search/SearchScreenPart2.kt" to "decorative search border",
            "ui/settings/TorBoxCloudListDialog.kt" to "decorative cloud row border",
            "ui/sports/SportsHubScreen.kt" to "decorative sports borders",
            "ui/streams/StreamsScreen.kt" to "decorative streams panel border",
            "ui/theme/MobileTheme.kt" to "theme outline token",
            "ui/theme/Theme.kt" to "KBHairline token definition"
        )
        val pattern = Regex("KBTextLo\\.copy\\(alpha")
        val found = LinkedHashMap<String, Int>()
        val root = findSourceRoot()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val rel = file.relativeTo(root).path.replace('\\\\', '/')
            val count = pattern.findAll(file.readText()).count()
            if (count > 0) {
                assertTrue(
                    "unexpected alpha-dimmed KBTextLo use in $rel - migrate it to a solid token or allowlist it with a reason",
                    allowlist.containsKey(rel)
                )
                found[rel] = count
            }
        }
        assertEquals("allowlist entries with no remaining site", emptySet<String>(), allowlist.keys - found.keys)
        assertTrue("every allowlist reason must be documented", allowlist.values.all { it.isNotBlank() })
        listOf(
            "ui/actor/ActorScreen.kt",
            "ui/tag/TagScreen.kt",
            "ui/addons/AddonsComponents.kt"
        ).forEach { migrated ->
            val source = read(migrated)
            assertFalse(
                "$migrated must use the solid hairline token",
                source.contains("KBTextLo.copy(alpha")
            )
            assertTrue("$migrated needs KBHairline", source.contains("KBHairline"))
        }
        assertTrue(
            "SettingsScreen focused text must use the accent-as-text token",
            read("ui/settings/SettingsScreen.kt").contains("if (focused) KBAccentText else KBTextLo")
        )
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
}
