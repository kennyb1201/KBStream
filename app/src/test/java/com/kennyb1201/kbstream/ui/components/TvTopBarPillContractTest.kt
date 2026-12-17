package com.kennyb1201.kbstream.ui.components

import com.kennyb1201.kbstream.Screen
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The modern TV top bar (spec 2026-12-17): one floating translucent pill shared
 * by Home and the shell overlay, with a sliding focus indicator, a distinct
 * current-destination dot, and title-case icon+label items.
 *
 * Source-reading style for the chrome shape, plus pure unit checks for the
 * destination derivation and the indicator's seeding/target rules.
 */
class TvTopBarPillContractTest {

    private val sourceRoot = findSourceRoot()
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
    private val overlay = source("com/kennyb1201/kbstream/ui/components/TvTopBarOverlay.kt")
    private val destination = source("com/kennyb1201/kbstream/ui/components/TopBarDestination.kt")
    private val activity = source("com/kennyb1201/kbstream/MainActivity.kt")

    private val bar = home.substringAfter("/**\n * One measured item of the floating top-bar pill.")
        .substringBefore("/** Human-readable origin of a resolved trailer source")

    @Test
    fun `one shared floating pill carries the exact surface and geometry values`() {
        assertEquals(
            "one TopActionBar serves both hosts",
            1,
            home.countOccurrences("internal fun TopActionBar(")
        )
        assertFalse(
            "the overlay must not restyle the pill",
            overlay.contains("KBSurfaceRaised") ||
                overlay.contains("KBShapePill") ||
                overlay.contains(".height(64.dp)")
        )
        assertEquals(
            "pill fill: raised surface at 0.82 alpha, once",
            1,
            bar.countOccurrences("KBSurfaceRaised.copy(alpha = 0.82f)")
        )
        assertEquals(
            "pill border: 1dp KBTextLo 0.18, once",
            1,
            bar.countOccurrences("border(1.dp, KBTextLo.copy(alpha = 0.18f), KBShapePill)")
        )
        assertEquals(
            "pill shadow: 12dp, once",
            1,
            bar.countOccurrences("shadow(12.dp, KBShapePill)")
        )
        assertEquals(
            "pill height: 64dp, once",
            1,
            bar.countOccurrences(".height(64.dp)")
        )
        assertEquals(
            "pill margins: 40dp sides, 20dp top, once",
            1,
            bar.countOccurrences(".padding(start = 40.dp, end = 40.dp, top = 20.dp)")
        )
        assertTrue("inner padding is 8dp", bar.contains(".padding(8.dp)"))
        assertTrue("item height is 48dp", bar.contains(".height(48.dp)"))
        assertTrue(
            "item horizontal padding is 18dp",
            bar.contains("Modifier.padding(horizontal = 18.dp)")
        )
        assertTrue(
            "icon is 24dp with a 10dp gap to the label",
            bar.contains("Modifier.size(24.dp)") &&
                bar.contains("Modifier.width(10.dp)")
        )
        assertEquals(
            "indicator fill: accent 0.18, once",
            1,
            bar.countOccurrences("KBAccent.copy(alpha = 0.18f)")
        )
        assertEquals(
            "indicator border: 1dp accent 0.35, once",
            1,
            bar.countOccurrences("border(1.dp, KBAccent.copy(alpha = 0.35f), KBShapePill)")
        )
        assertTrue(
            "focus ring is a 2dp solid accent border",
            bar.contains("width = 2.dp,") && bar.contains("if (focused) KBAccent else Color.Transparent")
        )
        assertTrue(
            "avatar slot is 56dp with a 1dp x 32dp divider",
            bar.contains(".width(56.dp)") &&
                bar.contains(".width(1.dp)") &&
                bar.contains(".height(32.dp)") &&
                bar.contains("KBTextLo.copy(alpha = 0.18f)")
        )
    }

    @Test
    fun `the scrim is softened and shared by both hosts`() {
        assertTrue(
            "scrim: 140dp tall, KBVoid 0.72 -> 0.35 -> transparent",
            overlay.contains("TvTopBarScrim(") &&
                overlay.contains(".height(140.dp)") &&
                overlay.contains("KBVoid.copy(alpha = 0.72f)") &&
                overlay.contains("KBVoid.copy(alpha = 0.35f)")
        )
        assertTrue("Home paints the shared scrim", home.contains("TvTopBarScrim {"))
        assertTrue("the overlay paints the shared scrim", overlay.contains("TvTopBarScrim {"))
        assertFalse("the old 0.96 stop is gone from Home", home.contains("KBVoid.copy(alpha = .96f)"))
        assertFalse("the old 0.96 stop is gone from the overlay", overlay.contains("KBVoid.copy(alpha = .96f)"))
    }

    @Test
    fun `HOME is always present in both hosts and focuses first`() {
        assertTrue(
            "all five destinations render unconditionally, in order",
            bar.contains("TopBarDestination.entries.forEach { destination ->")
        )
        assertFalse(
            "HOME is no longer omitted on Home",
            bar.contains("if (onOpenHome != null)")
        )
        assertTrue(
            "onOpenHome is non-null everywhere",
            home.contains("onOpenHome: () -> Unit") &&
                home.contains("onOpenHome = {\n                        dismissTopBar()\n                    }")
        )
        assertTrue(
            "Home passes HOME as its current destination",
            home.contains("currentDestination = TopBarDestination.HOME,")
        )
        assertTrue(
            "the shell derives the destination from the screen",
            activity.contains("private fun Screen.appTopBarDestination(): TopBarDestination?") &&
                activity.contains("currentDestination = screen.appTopBarDestination(),") &&
                overlay.contains("currentDestination: TopBarDestination?,") &&
                overlay.contains("currentDestination = currentDestination,")
        )
        assertTrue(
            "the first-focus requester sits on HOME unconditionally",
            bar.contains("if (destination == TopBarDestination.HOME)") &&
                bar.contains("Modifier.focusRequester(firstActionFocusRequester)")
        )
        assertTrue(
            "pressing HOME when already on Home dismisses instead of navigating",
            bar.contains("if (currentDestination == TopBarDestination.HOME) onDismiss() else onOpenHome()")
        )
    }

    @Test
    fun `current dot comes from the passed destination, never focus`() {
        assertTrue(
            "the current flag is the passed destination comparison",
            bar.contains("isCurrent = destination == currentDestination,")
        )
        val dotStart = bar.indexOf("if (isCurrent) {")
        assertTrue("the dot is drawn only for the current destination", dotStart >= 0)
        val dotBlock = bar.substring(dotStart, dotStart + 220)
        assertTrue(
            "dot is 4dp accent",
            dotBlock.contains(".size(4.dp)") && dotBlock.contains("KBAccent")
        )
        assertFalse("the dot must not read focus", dotBlock.contains("focused"))
        assertTrue(
            "avatar has no current state",
            bar.contains("itemKey = \"avatar\",") && bar.contains("selected = null,")
        )
    }

    @Test
    fun `title-case labels, icon pairs, and no blur dependency`() {
        listOf(
            "HOME(\"Home\"",
            "SEARCH(\"Search\"",
            "GUIDE(\"TV Guide\"",
            "LIBRARY(\"Library\"",
            "SETTINGS(\"Settings\""
        ).forEach { entry ->
            assertTrue("destination label: $entry", destination.contains(entry))
        }
        listOf("\"HOME\"", "\"SEARCH\"", "\"TV GUIDE\"", "\"LIBRARY\"", "\"SETTINGS\"").forEach {
            assertFalse("uppercase chip label remains: $it", bar.contains(it))
        }
        assertTrue(
            "icons are filled/outline pairs",
            destination.contains("selectedIcon: ImageVector") &&
                destination.contains("unselectedIcon: ImageVector") &&
                destination.contains("Icons.Filled.") &&
                destination.contains("Icons.Outlined.")
        )
        assertTrue(
            "labels use labelLarge with SemiBold active / Medium otherwise",
            bar.contains("style = MaterialTheme.typography.labelLarge,") &&
                bar.contains("if (active) FontWeight.SemiBold else FontWeight.Medium,")
        )
        assertFalse("no blur in the bar", home.contains(".blur(") || overlay.contains(".blur("))
        val gradle = File(sourceRoot.parentFile.parentFile.parentFile.parentFile, "build.gradle.kts")
        val appGradle = File(sourceRoot.parentFile.parentFile.parentFile, "build.gradle.kts")
        listOf(gradle, appGradle).filter { it.isFile }.forEach { file ->
            assertFalse("no haze dependency in ${file.name}", file.readText().contains("haze"))
        }
    }

    @Test
    fun `bar reports focus and keeps Down dismissal on every item`() {
        assertTrue(
            "focus reporting line Home's hand-off reads is unchanged",
            bar.contains(".onFocusChanged { onBarFocusChanged(it.hasFocus) },")
        )
        assertTrue(
            "Down on any item dismisses the bar",
            bar.contains("event.key == Key.DirectionDown") &&
                bar.contains("onDismiss()") &&
                bar.contains("true")
        )
        assertTrue(
            "items are Role.Tab with selected = current",
            bar.contains("role = Role.Tab,") && bar.contains("selected = isCurrent,")
        )
    }

    @Test
    fun `destination derivation lights the five screens and nothing else`() {
        assertEquals(TopBarDestination.HOME, Screen.Home.tvTopBarDestination())
        assertEquals(TopBarDestination.SEARCH, Screen.Search.tvTopBarDestination())
        assertEquals(TopBarDestination.GUIDE, Screen.Guide.tvTopBarDestination())
        assertEquals(TopBarDestination.LIBRARY, Screen.Library.tvTopBarDestination())
        assertEquals(TopBarDestination.SETTINGS, Screen.Settings.tvTopBarDestination())
        assertNull(Screen.Detail("movie", "1").tvTopBarDestination())
        assertNull(Screen.CatalogGrid("Title", "Addon").tvTopBarDestination())
        assertNull(Screen.Addons().tvTopBarDestination())
        assertNull(Screen.Simkl().tvTopBarDestination())
        assertNull(Screen.ProfilePicker().tvTopBarDestination())
    }

    @Test
    fun `indicator seeds under HOME and targets measured item bounds`() {
        val bounds = mapOf(
            "avatar" to TopBarIndicatorBounds(left = 8f, width = 56f),
            "HOME" to TopBarIndicatorBounds(left = 65f, width = 104f),
            "SEARCH" to TopBarIndicatorBounds(left = 169f, width = 118f)
        )
        assertEquals(
            "no focus yet seeds on HOME",
            bounds["HOME"],
            topBarIndicatorTarget(null, emptyMap<String, TopBarIndicatorBounds>().plus(bounds))
        )
        assertEquals(
            "focus on the avatar slot measures like any item",
            bounds["avatar"],
            topBarIndicatorTarget("avatar", bounds)
        )
        assertEquals(
            "focus on Search slides to Search bounds",
            bounds["SEARCH"],
            topBarIndicatorTarget("SEARCH", bounds)
        )
        assertNull("an unmeasured target stays unseeded", topBarIndicatorTarget("GUIDE", bounds))
        assertTrue("first frame snaps, no slide from x=0", topBarIndicatorShouldSnap(false, 180))
        assertTrue("reduced motion snaps", topBarIndicatorShouldSnap(true, 0))
        assertFalse("normal focus move slides", topBarIndicatorShouldSnap(true, 180))
    }

    private fun String.countOccurrences(needle: String): Int {
        var count = 0
        var at = indexOf(needle)
        while (at >= 0) {
            count++
            at = indexOf(needle, at + needle.length)
        }
        return count
    }

    private fun source(relative: String): String =
        File(sourceRoot, relative).readText()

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
