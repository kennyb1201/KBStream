package com.kennyb1201.kbstream.data.settings

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D contract: in-app locale application, recreate/focus, translations, RTL gate. */
class LanguageSelectorBatchDContractTest {

    @Test
    fun `display locale keeps Auto and English byte-identical to the US default`() {
        assertEquals(Locale.US, AppLanguage.displayLocale(""))
        assertEquals(Locale.US, AppLanguage.displayLocale("en"))
        assertEquals(Locale.US, AppLanguage.displayLocale("auto"))
        assertEquals(Locale.forLanguageTag("es"), AppLanguage.displayLocale("es"))
        assertEquals(Locale.forLanguageTag("de"), AppLanguage.displayLocale("de"))
        assertEquals(Locale.forLanguageTag("ja"), AppLanguage.displayLocale("ja"))
        assertTrue(AppLanguage.languageChangesLocale("", "es"))
        assertTrue(AppLanguage.languageChangesLocale("", "fr"))
        assertFalse(AppLanguage.languageChangesLocale("es", "ES"))
    }

    @Test
    fun `activities apply the app locale and recreate only when the pick changes locale`() {
        val root = findSourceRoot()
        val main = File(root, "MainActivity.kt").readText()
        val settings = File(root, "ui/settings/SettingsScreen.kt").readText()
        val mobile = File(root, "ui/mobile/SettingsScreenMobile.kt").readText()
        assertTrue(main.contains("override fun attachBaseContext(newBase: Context)"))
        assertTrue(main.contains("AppLanguage.localizedContext(newBase)"))
        assertTrue(settings.contains("AppLanguage.languageChangesLocale(previous, code)"))
        assertTrue(settings.contains("AppLanguage.requestFocusAfterRecreate(\"language.app\")"))
        assertTrue(settings.contains("(context as? Activity)?.recreate()"))
        assertTrue(settings.contains("AppLanguage.consumeFocusAfterRecreate(\"language.app\")"))
        assertTrue(mobile.contains("(context as? Activity)?.recreate()"))
    }

    @Test
    fun `Spanish German and Japanese resources exist while Arabic waits for its RTL pass`() {
        val res = findResRoot()
        listOf("es", "de", "ja").forEach { lang ->
            val file = File(res, "values-$lang/strings.xml")
            assertTrue("missing values-$lang/strings.xml", file.isFile)
            val text = file.readText()
            assertTrue("$lang has no translated settings copy", text.contains("settings_app_language"))
            assertTrue("$lang has no region copy", text.contains("settings_region"))
        }
        val locales = File(res, "xml/locales_config.xml").readText()
        assertTrue(locales.contains("android:name=\"es\""))
        assertTrue(
            "Arabic/RTL waits for its dedicated pass",
            File(res, "values-ar").listFiles { file -> file.name.endsWith(".xml") }.orEmpty().isEmpty()
        )
    }

    @Test
    fun `display formatting uses app locale while internal Locale US stays pinned`() {
        val formats = File(findSourceRoot(), "data/format/DateFormats.kt").readText()
        assertTrue(formats.contains("AppLanguage.currentDisplayLocale()"))
        assertTrue(formats.contains("private fun us(pattern: String): DateTimeFormatter"))
        assertTrue(formats.contains("DateTimeFormatter.ofPattern(pattern, Locale.US)"))
        val rating = File(findSourceRoot(), "ui/components/KBMetaLine.kt").readText()
        assertTrue(rating.contains("AppLanguage.currentDisplayLocale()"))
        assertFalse(rating.contains("String.format(Locale.US"))
    }

    private fun findResRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/res")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("res root not found")
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(
                dir,
                "app/src/main/java/com/kennyb1201/kbstream"
            )
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("source root not found")
    }
}
