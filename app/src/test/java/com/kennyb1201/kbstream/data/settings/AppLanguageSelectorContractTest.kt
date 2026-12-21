package com.kennyb1201.kbstream.data.settings

import com.kennyb1201.kbstream.data.tmdb.TmdbLanguage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A invariant: Auto and explicit English stay byte-identical to the
 * pre-selector app; Spanish drives metadata, browse and content language
 * together; audio/subtitle seeding happens once and never overwrites a
 * deliberate choice; profiles stay isolated.
 */
class AppLanguageSelectorContractTest {

    @Test
    fun `Auto and English stay byte-identical while Spanish drives all three outputs`() {
        val auto = AppLanguage.resolved(
            explicitCode = "",
            audioPreference = "es",
            deviceTag = "en-US",
            browseEnglishOnly = true
        )
        assertEquals("es", auto.metadataTag) // legacy audio preference under Auto
        assertEquals("en", auto.preferredContentTag)
        assertEquals("en", auto.uiTag)
        assertEquals("en", auto.browseFilter)

        val autoOff = AppLanguage.resolved("", "es", "en-US", browseEnglishOnly = false)
        assertNull(autoOff.browseFilter)
        assertEquals("es", autoOff.metadataTag)

        val english = AppLanguage.resolved("en", "es", "en-US", browseEnglishOnly = true)
        assertEquals("en", english.metadataTag) // explicit English ignores audio pref
        assertEquals("en", english.preferredContentTag)
        assertEquals("en", english.uiTag)
        assertEquals("en", english.browseFilter)

        val spanish = AppLanguage.resolved("es", "en", "en-US", browseEnglishOnly = true)
        assertEquals("es", spanish.metadataTag)
        assertEquals("es", spanish.preferredContentTag)
        assertEquals("es", spanish.uiTag)
        assertEquals("es", spanish.browseFilter)

        val spanishOff = AppLanguage.resolved("es", "en", "en-US", browseEnglishOnly = false)
        assertNull(spanishOff.browseFilter) // toggle override preserved
        assertEquals("es", spanishOff.metadataTag)
    }

    @Test
    fun `metadata resolution puts explicit app language first and keeps the legacy Auto chain`() {
        assertEquals("es", TmdbLanguage.resolveLanguageTag(null, "es", "en-US"))
        assertEquals("es", TmdbLanguage.resolveLanguageTag("", "es", "en-US"))
        assertEquals("en", TmdbLanguage.resolveLanguageTag("en", "es", "en-US"))
        assertEquals("es", TmdbLanguage.resolveLanguageTag("es", "en", "en-US"))
        assertEquals("en-US", TmdbLanguage.resolveLanguageTag("", "", "en-US"))

        assertNull(TmdbLanguage.metadataLanguageFor(TmdbLanguage.resolveLanguageTag("en", "es", "en-US")))
        assertEquals("es", TmdbLanguage.metadataLanguageFor(TmdbLanguage.resolveLanguageTag("es", "en", "en-US")))
        assertEquals("es", TmdbLanguage.metadataLanguageFor(TmdbLanguage.resolveLanguageTag("", "es", "en-US")))
    }

    @Test
    fun `first explicit pick seeds only Auto audio and subtitle choices once`() {
        val first = AppLanguage.seedDefaults("", "es", alreadySeeded = false, audioPreference = "", subtitlePreference = "")
        assertEquals("es", first.audio)
        assertEquals("es", first.subtitle)
        assertTrue(first.seeded)

        val deliberateAudio = AppLanguage.seedDefaults("", "es", false, "ja", "")
        assertNull(deliberateAudio.audio)
        assertEquals("es", deliberateAudio.subtitle)
        assertTrue(deliberateAudio.seeded)

        val deliberateSubtitle = AppLanguage.seedDefaults("", "es", false, "", "en")
        assertEquals("es", deliberateSubtitle.audio)
        assertNull(deliberateSubtitle.subtitle)

        val laterPick = AppLanguage.seedDefaults("es", "fr", alreadySeeded = true, audioPreference = "", subtitlePreference = "")
        assertNull(laterPick.audio)
        assertNull(laterPick.subtitle)
        assertTrue(laterPick.seeded)

        val legacyExplicit = AppLanguage.seedDefaults("en", "es", alreadySeeded = false, "", "")
        assertNull(legacyExplicit.audio)
        assertNull(legacyExplicit.subtitle)
        assertTrue(legacyExplicit.seeded)

        val backToAuto = AppLanguage.seedDefaults("es", "", alreadySeeded = false, "", "")
        assertNull(backToAuto.audio)
        assertNull(backToAuto.subtitle)
        assertFalse(backToAuto.seeded)
    }

    @Test
    fun `profile isolation and supported language list`() {
        val profileA = AppLanguage.resolved("es", "", "en-US", true)
        val profileB = AppLanguage.resolved("", "", "en-US", true)
        assertEquals("es", profileA.browseFilter)
        assertEquals("en", profileB.browseFilter)
        assertEquals("es", profileA.metadataTag)
        assertEquals("en-US", profileB.metadataTag)

        assertEquals(
            listOf("", "en", "es", "fr", "de", "ja", "ko", "zh-Hans", "pt", "it", "ru"),
            AppLanguage.OPTIONS.map { it.code }
        )
        assertEquals("Español", AppLanguage.label("es"))
        assertEquals("Spanish", AppLanguage.englishName("es"))
        assertEquals("en", AppLanguage.normalize("EN"))
        assertEquals("zh-Hans", AppLanguage.normalize("zh"))
        assertEquals("zh-Hans", AppLanguage.normalize("zh-Hans"))
        assertEquals("", AppLanguage.normalize("auto"))
        assertEquals("", AppLanguage.normalize("xx"))
        assertEquals("Spanish", AppLanguage.filterLanguageName("es"))
        assertEquals("English", AppLanguage.filterLanguageName(""))
    }

    @Test
    fun `pref is synced and the selector is wired on both form factors`() {
        val prefs = read("data/settings/AppPreferences.kt")
        assertTrue(prefs.contains("KEY_APP_LANGUAGE = \"app_language\""))
        assertTrue(prefs.contains("fun setAppLanguage(") && prefs.contains("AppLanguage.seedDefaults("))
        assertTrue(prefs.contains("plan.audio?.let") && prefs.contains("plan.subtitle?.let"))
        assertTrue(prefs.contains("fun getAppLanguage(context: Context)"))

        val sync = read("data/sync/SyncPrefsPayload.kt")
        assertTrue(sync.contains("\"app_language\""))
        assertTrue(sync.contains("\"app_language_defaults_seeded\""))

        val tmdb = read("data/tmdb/TmdbLanguage.kt")
        assertTrue(tmdb.contains("fun resolveLanguageTag("))
        assertTrue(tmdb.contains("explicitAppLanguage = appContext?.let { AppPreferences.getAppLanguage(it) }"))
        val repo = read("data/tmdb/TmdbRepository.kt")
        assertTrue(repo.contains("internal fun browseLanguage(): String? = AppLanguage.browseFilter(appContext)"))

        val tv = read("ui/settings/SettingsScreen.kt")
        assertTrue(tv.contains("AppLanguagePickerDialog("))
        assertTrue(tv.contains("AppLanguage.filterLanguageName(appLanguage)"))
        assertTrue(tv.contains("R.string.settings_only_show_language_titles"))
        val mobile = read("ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("AppLanguage.PICKER_OPTIONS"))
        assertTrue(mobile.contains("searchKey = \"language.app\""))
        assertTrue(mobile.contains("R.string.settings_only_show_language_titles"))
        val search = read("ui/settings/SettingsSearch.kt")
        assertTrue(search.contains("\"language.app\""))
        val strings = readResource("values/strings.xml")
        assertTrue(strings.contains("settings_only_show_language_titles"))
        assertTrue(strings.contains("settings_app_language_coverage_note"))
    }

    private fun read(relative: String): String {
        val file = File(findMainJavaRoot(), "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun readResource(relative: String): String {
        val root = File(findMainJavaRoot().parentFile, "res")
        val file = File(root, relative)
        assertTrue("resource missing: $file", file.isFile)
        return file.readText()
    }

    private fun findMainJavaRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
