package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings Batches B, C, E and G joins that can be pinned without an Android
 * device: the shared kids gate, search correctness, language coverage and the
 * honesty/default fixes.
 */
class SettingsImprovementsContractTest {

    private val root = "com/kennyb1201/kbstream"
    private val tv by lazy { read("$root/ui/settings/SettingsScreen.kt") }
    private val mobile by lazy { read("$root/ui/mobile/SettingsScreenMobile.kt") }
    private val search by lazy { read("$root/ui/settings/SettingsSearch.kt") }
    private val lock by lazy { read("$root/ui/settings/SettingsKidsLock.kt") }
    private val syncSection by lazy { read("$root/ui/settings/SyncSection.kt") }
    private val prefs by lazy { read("$root/data/settings/AppPreferences.kt") }
    private val syncPrefs by lazy { read("$root/data/sync/SyncPrefsPayload.kt") }

    @Test
    fun `settings uses the one shared parent-PIN gate on tv and phone`() {
        assertTrue(lock.contains("KidsGate.hasCredential"))
        assertTrue(lock.contains("parentPinPromptSpec"))
        assertTrue(lock.contains("submitParentPin"))
        assertTrue(lock.contains("KidsTimeGuard.setParentPin"))
        assertTrue(lock.contains("!profile.guest"))
        assertTrue(tv.contains("rememberSettingsKidsGate()") && tv.contains("LocalSettingsKidsGate"))
        assertTrue(mobile.contains("rememberSettingsKidsGate()") && mobile.contains("LocalSettingsKidsGate"))
        assertTrue(
            "search jumps go through the gate on both surfaces",
            tv.contains("settingsKidsGate.gate(entry.key)") &&
                mobile.contains("settingsKidsGate.gate(entry.key)")
        )
        assertTrue(
            "toggle and navigation rows gate on both surfaces",
            tv.contains("kidsGate?.gate(searchEntry?.key)") &&
                mobile.contains("gate.gate(searchEntry?.key)") &&
                mobile.contains("kidsGate?.gate(searchEntry?.key)")
        )
        assertFalse("no second verification implementation in Settings", tv.contains("verifyParentPin("))
    }

    @Test
    fun `sign out clears the password and asks first`() {
        assertTrue(syncSection.contains("if (authState is SupabaseSync.AuthState.SignedIn) password = \"\""))
        assertTrue(syncSection.contains("confirmSignOut"))
        assertTrue(syncSection.contains("password = \"\"\n                                confirmSignOut = false"))
        assertTrue(mobile.contains("if (authState is SupabaseSync.AuthState.SignedIn) password = \"\""))
        assertTrue(mobile.contains("confirmSignOut = false"))
    }

    @Test
    fun `search is time-budgeted in one unit and offers sync keys only when available`() {
        assertTrue(search.contains("syncKeysAvailable: Boolean = true"))
        assertTrue(search.contains("it.key == \"sync.keys-ring\""))
        assertTrue(
            "the badges row indexes the Interface pane it lives in",
            search.substringAfter("\"integrations.badges-above\"").take(120)
                .contains("SettingsPane.INTERFACE")
        )
        assertTrue(
            "TV Back clears the query before leaving",
            tv.contains("if (settingsSearchQuery.isNotBlank()) {\n            settingsSearchQuery = \"\"")
        )
        assertTrue(mobile.contains("BackHandler(enabled = query.isNotBlank()) { query = \"\" }"))
        assertTrue(mobile.contains("R.string.setup_clear"))
    }

    @Test
    fun `language picker states real coverage per language`() {
        listOf(
            "app/src/main/res/values/strings.xml",
            "app/src/main/res/values-es/strings.xml",
            "app/src/main/res/values-de/strings.xml",
            "app/src/main/res/values-ja/strings.xml"
        ).forEach { path ->
            val text = File(findProjectRoot(), path).readText()
            assertTrue("$path missing coverage_full", text.contains("settings_app_language_coverage_full"))
            assertTrue("$path missing coverage_fallback", text.contains("settings_app_language_coverage_fallback"))
        }
        assertTrue(tv.contains("AppLanguage.uiCoverage(code)"))
        assertTrue(mobile.contains("AppLanguage.uiCoverage(code)"))
    }

    @Test
    fun `honesty and default fixes for anime mpv, prewarm, 24fps and new rows`() {
        assertTrue(
            "Play Anime in MPV defaults ON while an explicit stored OFF stays OFF",
            prefs.contains("getBoolean(KEY_MPV_FOR_ANIME, true)")
        )
        assertTrue(
            "prewarm is declared device-local with the other excluded prefs",
            syncPrefs.substringAfter("internal val EXCLUDED_PREF_KEYS").contains("\"prewarm_next_episode\"")
        )
        assertTrue(tv.contains("R.string.settings_prefer_descriptive_audio"))
        assertTrue(mobile.contains("R.string.settings_prefer_descriptive_audio"))
        assertTrue(tv.contains("R.string.settings_youtube_po_token"))
        assertTrue(mobile.contains("R.string.settings_youtube_po_token"))
        assertTrue(tv.contains("AppPreferences.setPreferDescriptiveAudio"))
        assertTrue(mobile.contains("AppPreferences.setPreferDescriptiveAudio"))
        assertTrue(tv.contains("AppPreferences.setYouTubePoTokenEnabled"))
        assertTrue(mobile.contains("AppPreferences.setYouTubePoTokenEnabled"))
        assertTrue(
            "phone MPV rows are behind the libmpv check",
            mobile.substringAfter("if (PlayerEngine.isMpvAvailable()) {\n            SettingsToggleMobile(")
                .substringBefore("// Only meaningful where libmpv exists")
                .contains("searchKey = \"playback.24fps-mpv\"")
        )
    }

    @Test
    fun `the 24fps copy names the shipped 1080p and Dolby Vision rules in every locale`() {
        listOf("values", "values-es", "values-de", "values-ja").forEach { dir ->
            val text = File(findProjectRoot(), "app/src/main/res/$dir/strings.xml").readText()
            val line = text.lines().first { it.contains("name=\"settings_play_24_fps_titles_in_mpv_for\"") }
            assertTrue("$dir 24fps copy must name 1080p", line.contains("1080p"))
            assertTrue("$dir 24fps copy must name Dolby Vision", line.contains("Dolby Vision"))
        }
    }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("project root not found")
    }

    private fun findSourceRoot(): File = File(findProjectRoot(), "app/src/main/java")
}
