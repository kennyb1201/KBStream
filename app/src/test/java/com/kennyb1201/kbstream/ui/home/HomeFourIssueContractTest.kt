package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 2026-12-24 (Home four-issue fix): hero/billboard markers stay off,
 * Manage Rails stays out of the top bars, and the touch/TV catalog managers
 * keep one scroll owner with a safe viewport.
 */
class HomeFourIssueMarkerContractTest {

    @Test
    fun `hero billboard and spotlight panel paint no watch marker`() {
        val home = source(HOME)
        assertFalse("TV Modern hero paints no watched badge", home.contains("WatchedCheckBadge("))
        assertFalse("TV Modern hero paints no eye badge", home.contains("WatchedEyeBadge("))
        assertFalse("hero badge row is gone", home.contains("watchBadgeRow"))

        val mobile = source(MOBILE_HOME)
        assertFalse("phone billboard paints no watched badge", mobile.contains("WatchedCheckBadge("))
        assertFalse("phone billboard paints no eye badge", mobile.contains("WatchedEyeBadge("))
        val billboard = mobile.substring(
            mobile.indexOf("internal fun MobileBillboard("),
            mobile.indexOf("private fun BillboardAction(")
        )
        assertFalse(
            "MobileHero carries no marker flags",
            billboard.contains("isPartiallyWatched: Boolean = false") ||
                billboard.contains("isWatched = isWatched(page.preview)")
        )
        assertFalse(
            "MobileBillboard carries no marker lambdas",
            billboard.contains("isWatched: (MetaPreview) -> Boolean")
        )

        val spotlight = source(SPOTLIGHT_PREVIEW)
        assertFalse("Spotlight panel paints no watched glyph", spotlight.contains("snapshot.isWatched"))
        assertFalse(
            "Spotlight panel paints no eye badge",
            spotlight.contains("snapshot.isPartiallyWatched")
        )
        assertFalse(
            "Spotlight snapshot carries no marker fields",
            spotlight.contains("val isWatched: Boolean")
        )
    }

    @Test
    fun `card markers remain governed by the card eye setting`() {
        val poster = source(POSTER_CARD)
        assertTrue("poster cards keep their watched marker", poster.contains("watchedGlyph"))
        val landscape = source(LANDSCAPE_CARD)
        assertTrue("landscape cards keep their card marker paths", landscape.contains("Watched"))
    }

    @Test
    fun `Manage Rails is gone from both top bars while both doors remain`() {
        val home = source(HOME)
        val topBar = home.substring(
            home.indexOf("internal fun TopActionBar("),
            home.indexOf("private fun heroSourceOrigin(")
        )
        assertFalse("TV top bar has no Manage Rails parameter", topBar.contains("onManageRails"))
        assertFalse("TV top bar paints no Manage Rails item", topBar.contains("library_manage_rails"))
        assertTrue("TV recovery card keeps its door", home.contains("onRetry = onManageRails"))

        val mobile = source(MOBILE_HOME)
        val mobileTop = mobile.substring(
            mobile.indexOf("private fun MobileTopBar("),
            mobile.indexOf("private fun MobileHero(")
        )
        assertFalse("phone top bar has no Manage Rails parameter", mobileTop.contains("onManageRails"))
        assertFalse("phone top bar paints no Manage Rails text", mobileTop.contains("library_manage_rails"))
        assertTrue("phone recovery card keeps its door", mobile.contains("onClick = onManageRails"))

        val settings = source(SETTINGS_MOBILE)
        assertTrue(
            "phone Settings keeps Collections & Catalogs",
            settings.contains("onOpenCatalogManager = onOpenCatalogManager") &&
                settings.contains("R.string.settings_home_collections")
        )
    }

    @Test
    fun `touch dialogs use a safe viewport and one scroll owner`() {
        val touch = source(TOUCH_DIALOG)
        assertTrue(touch.contains("fun TouchDialogHost("))
        assertTrue(touch.contains("usePlatformDefaultWidth = false"))
        assertTrue(touch.contains("safeDrawingPadding()"))
        assertTrue(touch.contains("imePadding()"))
        assertTrue(touch.contains("fillHeight: Boolean = false"))
        assertTrue(touch.contains("widthIn(max = panelWidth)"))

        val manager = source(MOBILE_MANAGER)
        assertTrue("phone manager uses the safe host", manager.contains("TouchDialogHost("))
        assertTrue("phone manager fills the panel height", manager.contains("fillHeight = true"))
        val mainDialog = manager.substring(
            manager.indexOf("TouchDialogHost("),
            manager.indexOf("pendingRemoveUrl?.let")
        )
        assertTrue("phone manager has one scroll list", mainDialog.contains("LazyColumn("))
        assertEqualsCount(1, "LazyColumn(", mainDialog)
        assertTrue(
            "catalogs come before the billboard section",
            mainDialog.indexOf("itemsIndexed(items = visibleRows") <
                mainDialog.indexOf("item(key = \"billboard\")")
        )
        assertFalse(
            "imported sources are list items, not a fixed column",
            mainDialog.contains("collectionsState.profileUrls.forEach")
        )
    }

    @Test
    fun `TV catalog manager is viewport capped and wraps sources inside its list`() {
        val tv = source(TV_MANAGER)
        val dialog = tv.substring(
            tv.indexOf("internal fun CatalogManagerDialog("),
            tv.indexOf("internal fun ConfirmRemoveCollectionDialog(")
        )
        assertTrue(dialog.contains("usePlatformDefaultWidth = false"))
        assertTrue(dialog.contains("widthIn(max = 860.dp)"))
        assertTrue(dialog.contains("safeDrawingPadding()"))
        assertTrue("TV manager has one scroll list", dialog.contains("LazyColumn("))
        assertEqualsCount(1, "LazyColumn(", dialog)
        assertTrue(
            "TV imported sources wrap instead of overflowing",
            dialog.contains("FlowRow(")
        )
        assertFalse(
            "TV manager no longer fixes its width at 860dp",
            dialog.contains(".width(860.dp)")
        )
    }

    private fun assertEqualsCount(expected: Int, needle: String, text: String) {
        var count = 0
        var index = 0
        while (true) {
            val next = text.indexOf(needle, index)
            if (next < 0) break
            count++
            index = next + needle.length
        }
        assertTrue("expected $expected occurrence(s) of $needle, found $count", count == expected)
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val HOME = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val MOBILE_HOME = "com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt"
        const val SPOTLIGHT_PREVIEW = "com/kennyb1201/kbstream/ui/home/SpotlightPreview.kt"
        const val POSTER_CARD = "com/kennyb1201/kbstream/ui/components/PosterCard.kt"
        const val LANDSCAPE_CARD = "com/kennyb1201/kbstream/ui/components/LandscapeCard.kt"
        const val SETTINGS_MOBILE = "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        const val TOUCH_DIALOG = "com/kennyb1201/kbstream/ui/components/touch/TouchDialog.kt"
        const val MOBILE_MANAGER = "com/kennyb1201/kbstream/ui/mobile/HomeManagerDialogMobile.kt"
        const val TV_MANAGER = "com/kennyb1201/kbstream/ui/addons/AddonsHomeManagerDialog.kt"
    }
}
