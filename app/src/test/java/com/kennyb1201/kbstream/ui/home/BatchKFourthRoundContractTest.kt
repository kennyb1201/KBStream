package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch K of the fourth-round spec (M8-M12 drift). */
class BatchKFourthRoundContractTest {

    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `shared choice chip has focus scale and reduced motion`() {
        val chip = read("com/kennyb1201/kbstream/ui/components/KBChoiceChip.kt")
        assertTrue(chip.contains("animateFloatAsState"))
        assertTrue(chip.contains("rememberReducedMotion()"))
        assertTrue(chip.contains("graphicsLayer"))
    }

    @Test
    fun `tablet rail is a floating capsule without stock NavigationRail`() {
        val nav = read("com/kennyb1201/kbstream/ui/mobile/MobileBottomNav.kt")
        assertTrue(!nav.contains("NavigationRail("))
        assertTrue(!nav.contains("NavigationRailItem("))
        assertTrue(nav.contains("KBSurfaceRaised.copy(alpha = 0.82f)"))
        assertTrue(nav.contains("Modifier.size(24.dp)"))
        assertTrue(nav.contains("if (isSelected)"))
    }

    @Test
    fun `sleep timer sites use pill feedback and typography leaks are tokens`() {
        val native = read("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val external = read("com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt")
        assertTrue(!native.contains("android.widget.Toast\n            .makeText"))
        assertTrue(!external.contains("android.widget.Toast\n            .makeText"))
        assertTrue(native.contains("showPlayerToast(this, getString(R.string.player_toast_sleep_stopped))"))
        assertTrue(external.contains("showPillToast(this, getString(R.string.player_toast_sleep_stopped))"))
        val theme = read("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        assertTrue(theme.contains("val KBLogoPlate = Color(0xFF6B6B6B)"))
        val detail = read("com/kennyb1201/kbstream/ui/detail/DetailScreen.kt")
        val detailMobile = read("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
        assertTrue(!detail.contains("Color(0xFF6B6B6B)"))
        assertTrue(!detailMobile.contains("Color(0xFF6B6B6B)"))
        assertTrue(!read("com/kennyb1201/kbstream/ui/detail/DetailRatingsStrip.kt")
            .contains("MaterialTheme.colorScheme"))
        assertTrue(!read("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")
            .contains("MaterialTheme.colorScheme"))
        assertTrue(!read("com/kennyb1201/kbstream/ui/mobile/SportsHubScreenMobile.kt")
            .contains("MaterialTheme.colorScheme"))
        assertTrue(!read("com/kennyb1201/kbstream/ui/settings/MalConnectDialog.kt")
            .contains("fontSize ="))
        assertTrue(!read("com/kennyb1201/kbstream/ui/settings/AniListConnectDialog.kt")
            .contains("fontSize ="))
        assertTrue(!read("com/kennyb1201/kbstream/ui/settings/KitsuConnectDialog.kt")
            .contains("fontSize ="))
    }

    @Test
    fun `phone see all has large target and role`() {
        val home = read("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
        assertTrue(home.contains(".heightIn(min = 48.dp)"))
        assertTrue(home.contains("Role.Button"))
        assertTrue(home.contains("onClickLabel = \"See all\""))
    }
}
