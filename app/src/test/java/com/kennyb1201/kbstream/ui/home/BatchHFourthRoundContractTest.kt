package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch H of the fourth-round spec (M1 switches, M4 glyphs, M5 onboarding, M6 status pockets). */
class BatchHFourthRoundContractTest {

    private fun root(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java").isDirectory || File(dir, "app/src/main/java").isDirectory) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("project root missing")
    }

    private fun read(path: String): String {
        val base = File(root(), "app/src/main/java/$path").takeIf { it.isFile }
            ?: File(root(), "src/main/java/$path")
        return base.readText()
    }

    private fun uiFiles(): List<File> {
        val app = File(root(), "app/src/main/java/com/kennyb1201/kbstream/ui")
            .takeIf { it.isDirectory } ?: File(root(), "src/main/java/com/kennyb1201/kbstream/ui")
        return app.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun `one switch component with animation border and semantics`() {
        val sw = read("com/kennyb1201/kbstream/ui/components/KBSwitch.kt")
        assertTrue(sw.contains("animateDpAsState"))
        assertTrue(sw.contains("if (reducedMotion) 0 else 180"))
        assertTrue(sw.contains(".border(1.dp, if (checked) KBAccent else KBHairline"))
        assertTrue(sw.contains("Role.Switch"))
        assertTrue(sw.contains("onCheckedChange"))
        val stock = uiFiles().filter { it.name != "KBSwitch.kt" }.filter { file ->
            val text = file.readText()
            text.contains("import androidx.compose.material3.Switch") ||
                Regex("(?<![A-Za-z0-9_.])(?<!class )Switch\\(").containsMatchIn(text)
        }
        assertEquals("stock Switch( left: ${stock.map { it.name }}", 0, stock.size)
        assertTrue(read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt").contains("KBSwitch("))
        assertTrue(read("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt").contains("KBSwitch("))
    }

    @Test
    fun `glyph reorder buttons become labelled vector icons`() {
        val guide = read("com/kennyb1201/kbstream/ui/iptv/GuideScreen.kt")
        val sports = read("com/kennyb1201/kbstream/ui/sports/SportsHubScreen.kt")
        val guideMobile = read("com/kennyb1201/kbstream/ui/mobile/GuideScreenMobile.kt")
        assertTrue(guide.contains("KeyboardArrowUp"))
        assertTrue(guide.contains("contentDescription = spoken"))
        assertTrue(guide.contains("R.string.guide_move_group_up"))
        assertTrue(sports.contains("\"Move league up\""))
        assertTrue(guideMobile.contains("R.string.guide_move_group_up"))
    }

    @Test
    fun `onboarding anime dialog uses shared plate and pill primary`() {
        val tv = read("com/kennyb1201/kbstream/ui/onboarding/OnboardingScreen.kt")
        val phone = read("com/kennyb1201/kbstream/ui/mobile/OnboardingScreenMobile.kt")
        assertTrue(tv.contains("R.string.onboarding_anime_dialog_title"))
        assertTrue(tv.contains(".kbDialogPlate(KBShapeDialog)"))
        assertTrue(phone.contains("R.string.onboarding_anime_dialog_title"))
        assertTrue(phone.contains(".kbDialogPlate(KBShapeDialog)"))
        assertTrue(phone.contains("shape = KBShapePill"))
    }

    @Test
    fun `only KBSpinner draws CircularProgressIndicator`() {
        val offenders = uiFiles()
            .filter { it.name != "KBSpinner.kt" }
            .filter { it.readText().contains("CircularProgressIndicator") }
            .map { it.name }
        assertEquals("raw spinners: $offenders", 0, offenders.size)
    }
}
