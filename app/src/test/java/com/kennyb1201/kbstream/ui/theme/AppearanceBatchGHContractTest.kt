package com.kennyb1201.kbstream.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance batches G and H: scope/identity and the string/search closure.
 * Source contracts match the rest of the appearance suite: the Android SDK is
 * not present in every CI lane, so wiring and copy parity are pinned at the
 * source + resource text.
 */
class AppearanceBatchGHContractTest {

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

    private fun functionBody(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val rest = src.substring(start + signature.length)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    private val appearanceFiles = listOf(
        "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt",
        "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt",
        "com/kennyb1201/kbstream/ui/theme/Theme.kt",
        "com/kennyb1201/kbstream/ui/components/PosterEdge.kt",
        "com/kennyb1201/kbstream/ui/components/PosterBorder.kt",
        "com/kennyb1201/kbstream/ui/player/NightModeRules.kt",
        "com/kennyb1201/kbstream/ui/player/PlayerHdrDim.kt",
        "com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt",
        "com/kennyb1201/kbstream/ui/player/MpvSettingsSection.kt",
        "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
        "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt",
        "com/kennyb1201/kbstream/ui/player/PlayerInfoUi.kt",
        "com/kennyb1201/kbstream/ui/settings/ScreensaverTimeoutRow.kt"
    )

    // ── G1: geometry joins the per-profile synced appearance set ───────────

    @Test
    fun `G1 poster size and both landscape switches sync and publish`() {
        val sync = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        val synced = sync.substringAfter("internal val SYNCED_PREF_KEYS = setOf(")
            .substringBefore("internal val TV_SCOPED_SYNC_KEYS")
        listOf("poster_size", "home_landscape_cards", "landscape_posters").forEach { key ->
            assertTrue("$key must be in SYNCED_PREF_KEYS", synced.contains("\"$key\""))
        }
        assertTrue(
            "pre-upgrade geometry seeds its timestamp on first build",
            sync.contains("listOf(\"poster_size\", \"home_landscape_cards\", \"landscape_posters\")")
        )
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        listOf(
            "fun setPosterSize(",
            "fun setHomeLandscapeCards(",
            "fun setLandscapePosters("
        ).forEach { signature ->
            assertTrue(
                "$signature must publish the synced geometry",
                functionBody(prefs, signature).contains("syncDisplayPrefsBlob(context)")
            )
        }
    }

    // ── G2/G3: black stays per-profile; new profiles inherit the theme ─────

    @Test
    fun `G3 new profile copies the creator appearance and refreshes mirrors`() {
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        assertTrue(prefs.contains("internal fun copyAppearanceThemeForNewProfile("))
        val keys = prefs.substringAfter("private val APPEARANCE_THEME_KEYS = listOf(")
            .substringBefore(")")
        listOf(
            "accent_index",
            "custom_accent_color",
            "amoled_black",
            "pure_black_surface",
            "poster_edge",
            "poster_border_strength",
            "poster_size",
            "home_landscape_cards",
            "landscape_posters"
        ).forEach { key ->
            assertTrue("new profile must inherit $key", keys.contains("\"$key\""))
        }
        val profiles = source("com/kennyb1201/kbstream/data/sync/ProfileManager.kt")
        assertTrue(profiles.contains("import com.kennyb1201.kbstream.data.settings.AppPreferences"))
        assertTrue(profiles.contains("AppPreferences.copyAppearanceThemeForNewProfile(context, creatorId, profile.id)"))
        assertTrue(profiles.contains("refreshThemeMirrors(context)"))
    }

    // ── G4/G6: kids own-profile rows stay reachable; dark-only is stated ───

    @Test
    fun `G4 G6 kids appearance is own-profile and dark-only copy is painted`() {
        val lock = source("com/kennyb1201/kbstream/ui/settings/SettingsKidsLock.kt")
        val exempt = lock.substringAfter("private val OWN_PROFILE_APPEARANCE_KEYS: Set<String> = setOf(")
            .substringBefore("fun requiresPin")
        listOf(
            "interface.accent-color",
            "interface.accent-custom",
            "interface.dynamic-color",
            "interface.amoled",
            "interface.pure-black",
            "interface.24h-clock",
            "interface.poster-size",
            "interface.poster-border",
            "interface.poster-edges",
            "interface.landscape-home",
            "interface.landscape-everywhere"
        ).forEach { key ->
            assertTrue("$key must stay reachable on a kids profile", exempt.contains("\"$key\""))
        }
        assertFalse(
            "the screensaver gate stays Settings B1's, not exempted here",
            exempt.contains("screensaver")
        )
        assertTrue(lock.contains("key !in OWN_PROFILE_APPEARANCE_KEYS"))

        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        listOf("TV" to tv, "phone" to mobile).forEach { (surface, src) ->
            assertTrue("$surface must state dark-only", src.contains("R.string.settings_dark_only_note"))
            assertTrue(
                "$surface must state kids appearance is own-profile",
                src.contains("R.string.settings_kids_appearance_own_profile")
            )
        }
        val strings = resource("values/strings.xml")
        assertTrue(strings.contains("name=\"settings_dark_only_note\""))
        assertTrue(strings.contains("name=\"settings_kids_appearance_own_profile\""))
        assertFalse("no light/system theme resource is implied", strings.contains("name=\"settings_theme_mode\""))
    }

    // ── G5: AMOLED kills the artwork tint wash outside artwork ─────────────

    @Test
    fun `G5 artwork tint is dimmed under AMOLED and unchanged otherwise`() {
        val tint = source("com/kennyb1201/kbstream/ui/theme/ArtworkTint.kt")
        assertTrue(
            tint.contains("targetValue = if (visible && shown != null && !kbAmoledBlackState.value) maxAlpha else 0f")
        )
    }

    // ── H1/H2: palette vocabulary and A-G copy debt ────────────────────────

    @Test
    fun `H1 palette entries and edge labels are resource-backed`() {
        val theme = source("com/kennyb1201/kbstream/ui/theme/Theme.kt")
        val palette = Regex("KBAccentColor\\(R\\.string\\.accent_palette_").findAll(theme).count()
        assertEquals("24 palette names come from strings", 24, palette)
        assertFalse("no inline palette name remains", theme.contains("KBAccentColor(\""))
        listOf(
            "com/kennyb1201/kbstream/ui/components/PosterEdge.kt",
            "com/kennyb1201/kbstream/ui/components/PosterBorder.kt"
        ).forEach { path ->
            val edge = source(path)
            assertTrue("$path must use labelRes", edge.contains("labelRes: Int"))
            assertFalse("$path must not inline an English label", edge.contains("label: String"))
        }
    }

    @Test
    fun `H2 A-G copy debt is closed on both surfaces and player panels`() {
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        val removedCopy = listOf(
            "Accent editing is locked while Dynamic color is on",
            "Drag the bars until the highlight",
            "How strongly audio Night Mode compresses",
            "KBStream is designed dark-only",
            "Appearance changes on a kids profile apply"
        )
        listOf("TV" to tv, "phone" to mobile).forEach { (surface, src) ->
            removedCopy.forEach { copy ->
                assertFalse("$surface still inlines: $copy", src.contains("\"$copy"))
            }
            listOf(
                "settings_accent_dynamic_locked",
                "settings_night_strength_desc",
                "settings_dark_only_note",
                "settings_kids_appearance_own_profile"
            ).forEach { key ->
                assertTrue("$surface must read $key", src.contains("R.string.$key"))
            }
            if (surface == "phone") {
                assertTrue(
                    "phone custom caption comes from strings",
                    src.contains("R.string.settings_accent_drag_hint")
                )
            }
            assertTrue("$surface localizes Night strengths", src.contains("NightStrength.GENTLE.labelRes"))
            assertTrue("$surface localizes HDR levels", src.contains("R.string.settings_hdr_dim_level_light"))
        }
        listOf(
            "com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt",
            "com/kennyb1201/kbstream/ui/player/MpvSettingsSection.kt"
        ).forEach { path ->
            val panel = source(path)
            assertTrue("$path localizes the Night strength label", panel.contains("R.string.settings_night_strength"))
            assertFalse("$path must not inline a strength option", panel.contains("\"Gentle\""))
        }
        listOf(
            "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        ).forEach { path ->
            assertTrue(
                "$path localizes the passthrough-returning toast",
                source(path).contains("R.string.player_toast_passthrough_returning")
            )
        }
    }

    // ── H3: search entries and anchors ────────────────────────────────────

    @Test
    fun `H3 appearance search entries exist once and are anchored by identity`() {
        val index = source("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")
        val keys = Regex("SettingSearchEntry\\(\\s*\"([^\"]+)\"").findAll(index)
            .map { it.groupValues[1] }
            .toList()
        assertEquals("search entry keys must be unique", keys.size, keys.toSet().size)
        val required = listOf(
            "interface.accent-color",
            "interface.accent-custom",
            "interface.dynamic-color",
            "interface.poster-size",
            "interface.poster-border",
            "interface.poster-edges",
            "interface.screensaver-after"
        )
        required.forEach { key ->
            assertTrue("search index missing $key", key in keys)
            assertTrue("FULL copy must define $key", index.contains("\"$key\""))
        }
        val mobileOnly = index.substringAfter("internal val MOBILE_ONLY_SEARCH_KEYS: Set<String> = setOf(")
            .substringBefore(")")
        assertTrue("Dynamic color is phone-only in search", mobileOnly.contains("\"interface.dynamic-color\""))
        val tvOnly = index.substringAfter("internal val TV_ONLY_SEARCH_KEYS: Set<String> = setOf(")
            .substringBefore("// Entries whose row is drawn on the phone only")
        assertTrue("Screensaver After is TV-only in search", tvOnly.contains("\"interface.screensaver-after\""))

        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        listOf(
            "interface.poster-size",
            "interface.poster-border",
            "interface.poster-edges",
            "interface.home-layout",
            "interface.card-expand-delay"
        ).forEach { key ->
            assertTrue("TV must anchor $key by identity", tv.contains("SettingsSearchIndex.entryFor(\"$key\")"))
        }
        assertTrue(tv.contains("SettingsSearchIndex.entryFor(\"interface.accent-color\")"))
        assertTrue(tv.contains("SettingsSearchIndex.entryFor(\"interface.accent-custom\")"))
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("SettingsSearchIndex.entryFor(\"interface.accent-color\")"))
        assertTrue(mobile.contains("SettingsSearchIndex.entryFor(\"interface.accent-custom\")"))
        listOf(
            "interface.dynamic-color",
            "interface.poster-size",
            "interface.poster-border",
            "interface.poster-edges"
        ).forEach { key ->
            assertTrue("phone must attach $key", mobile.contains("searchKey = \"$key\""))
        }
        val screensaver = source("com/kennyb1201/kbstream/ui/settings/ScreensaverTimeoutRow.kt")
        assertTrue(screensaver.contains("SettingsSearchIndex.entryFor(\"interface.screensaver-after\")"))
        assertTrue(screensaver.contains(".searchAnchor(entry)"))
        assertTrue(screensaver.contains("LocalFlashingSetting.current"))
    }

    // ── H4: INFO proof labels localize; diagnostics paste stays English ────

    @Test
    fun `H4 INFO Night proof labels localize while paste and pure line stay English`() {
        val info = source("com/kennyb1201/kbstream/ui/player/PlayerInfoUi.kt")
        assertTrue(info.contains("fun localizeBlock(context: Context, block: String): String"))
        assertTrue(info.contains("NIGHT_PROOF"))
        assertTrue(info.contains("R.string.settings_night_strength"))
        assertTrue(info.contains("R.string.player_info_label_night"))
        assertTrue(info.contains("R.string.player_info_night_engaged_exo"))
        assertTrue(info.contains("R.string.player_info_night_engaged_mpv"))
        assertTrue(info.contains("R.string.player_info_night_bypassed_passthrough"))
        assertTrue(info.contains("String.format") || info.contains("getString(format"))
        val rules = source("com/kennyb1201/kbstream/ui/player/NightModeRules.kt")
        assertTrue("proof line stays English for paste/tests", rules.contains("fun audioProofLine("))
        assertTrue(
            "English proof label is kept outside the localized enum name",
            rules.contains("proofLabel") && rules.contains("Strength ") && rules.contains("strength.proofLabel")
        )
    }

    // ── H5/H6: locale parity and hardcoded-English denominator ─────────────

    @Test
    fun `H5 full locales have equal keys and every appearance reference exists`() {
        val locales = listOf("values", "values-es", "values-de", "values-ja", "values-fr")
        val namesByLocale = locales.associateWith { locale ->
            Regex("<string name=\"([^\"]+)\"").findAll(resource("$locale/strings.xml"))
                .map { it.groupValues[1] }
                .toList()
        }
        val english = namesByLocale.getValue("values")
        assertEquals("English string keys must be unique", english.size, english.toSet().size)
        assertTrue("English must carry at least the 2,210 base plus appearance strings", english.size >= 2210)
        locales.drop(1).forEach { locale ->
            val names = namesByLocale.getValue(locale)
            assertEquals("$locale key count must match English", english.size, names.size)
            assertEquals("$locale key set must match English", english.toSet(), names.toSet())
        }
        val referenced = appearanceFiles.flatMap { path ->
            Regex("R\\.string\\.([a-zA-Z0-9_]+)").findAll(source(path))
                .map { it.groupValues[1] }
                .toList()
        }.toSet()
        val englishSet = english.toSet()
        referenced.forEach { key ->
            assertTrue("appearance reference R.string.$key missing from English", key in englishSet)
            locales.drop(1).forEach { locale ->
                assertTrue(
                    "appearance reference R.string.$key missing from $locale",
                    key in namesByLocale.getValue(locale).toSet()
                )
            }
        }
        val requiredNew = listOf(
            "settings_accent_drag_hint",
            "settings_dark_only_note",
            "settings_kids_appearance_own_profile",
            "settings_accent_dynamic_locked",
            "settings_night_strength",
            "settings_visual_night",
            "settings_hdr_dim_level_light",
            "player_info_label_night",
            "player_toast_passthrough_returning"
        )
        requiredNew.forEach { key ->
            locales.forEach { locale ->
                assertTrue("$locale missing H key $key", key in namesByLocale.getValue(locale).toSet())
            }
        }
    }

    @Test
    fun `H6 hardcoded-English grep over appearance files is clean`() {
        val forbidden = listOf(
            "\"Accent editing is locked",
            "\"Drag the bars",
            "\"How strongly audio Night Mode",
            "\"Visual Night\"",
            "\"Small\" to 0"
        )
        appearanceFiles.forEach { path ->
            val src = source(path)
            forbidden.forEach { literal ->
                assertFalse("$path reintroduced a hardcoded appearance literal: $literal", src.contains(literal))
            }
        }
        listOf(
            "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt",
            "com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt"
        ).forEach { path ->
            val src = source(path)
            assertFalse("$path must not inline Poster Border", src.contains("\"Poster Border\""))
            assertFalse("$path must not inline Poster Edges", src.contains("\"Poster Edges\""))
        }
        val strings = resource("values/strings.xml")
        listOf(
            "settings_accent_drag_hint",
            "settings_level_low",
            "settings_level_high",
            "settings_level_max",
            "settings_dark_only_note",
            "settings_kids_appearance_own_profile",
            "settings_accent_dynamic_locked",
            "settings_night_strength",
            "settings_visual_night",
            "settings_hdr_dim_level_light",
            "player_toast_passthrough_returning"
        ).forEach { key ->
            assertTrue("H copy resource missing: $key", strings.contains("name=\"$key\""))
        }
    }
}
