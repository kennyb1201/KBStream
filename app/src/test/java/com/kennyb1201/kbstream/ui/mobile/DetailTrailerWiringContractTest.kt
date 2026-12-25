package com.kennyb1201.kbstream.ui.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phone Detail trailer controls and the billboard's own delay/mute wiring
 * (spec 2026-12-17).
 */
class DetailTrailerWiringContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun read(relative: String): String =
        File(sourceRoot, relative).readText()

    private fun mobileFile(name: String): String =
        read("com/kennyb1201/kbstream/ui/mobile/$name")

    @Test
    fun `phone Settings shows Detail rows and no hero autoplay or delay rows`() {
        val mobile = mobileFile("SettingsScreenMobile.kt")
        listOf(
            "R.string.settings_section_detail_trailers",
            "R.string.settings_detail_trailer_autoplay",
            "R.string.settings_detail_trailer_delay",
            "R.string.settings_mute_detail_trailers",
            "AppPreferences.getDetailTrailerAutoplay(context)",
            "AppPreferences.setDetailTrailerAutoplay(context, it)",
            "AppPreferences.getDetailTrailerDelayMs(context)",
            "AppPreferences.setDetailTrailerDelayMs(context, ms)"
        ).forEach { text ->
            assertTrue("phone Settings must contain $text", mobile.contains(text))
        }
        listOf(
            "Hero Trailers",
            "Hero trailer autoplay",
            "Hero trailer delay",
            "Mute hero trailers",
            "setHeroTrailerAutoplay",
            "setHeroTrailerDelayMs"
        ).forEach { text ->
            assertFalse("phone Settings must not contain $text", mobile.contains(text))
        }
    }

    @Test
    fun `TV Settings keeps hero rows and has no Detail rows`() {
        val tv = read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        listOf(
            "R.string.settings_hero_trailer_autoplay",
            "R.string.settings_mute_hero_trailers"
        ).forEach { text ->
            assertTrue("TV Settings must keep $text", tv.contains(text))
        }
        assertTrue(
            "TV Settings must keep the Hero Trailer Delay row",
            tv.contains("HeroTrailerDelayRow(")
        )
        listOf(
            "Detail trailer autoplay",
            "Detail trailer delay",
            "Mute Detail trailers"
        ).forEach { text ->
            assertFalse("TV Settings must not show $text", tv.contains(text))
        }
        listOf(
            "R.string.settings_detail_trailer_autoplay",
            "R.string.settings_detail_trailer_delay",
            "R.string.settings_mute_detail_trailers"
        ).forEach { key ->
            assertFalse("TV Settings must not show $key", tv.contains(key))
        }
    }

    @Test
    fun `Detail reads its own autoplay and delay and the shared mute`() {
        val detail = mobileFile("DetailScreenMobile.kt")
        assertTrue(detail.contains("AppPreferences.getDetailTrailerAutoplay(context)"))
        assertTrue(detail.contains("AppPreferences.getDetailTrailerDelayMs(context)"))
        assertTrue(detail.contains("AppPreferences.getHeroTrailerMuted(context)"))
        assertFalse(detail.contains("AppPreferences.getHeroTrailerAutoplay(context)"))
        assertFalse(detail.contains("AppPreferences.getHeroTrailerDelayMs(context)"))
    }

    @Test
    fun `phone billboard reads its own delay and mute and has no autoplay gate`() {
        val home = mobileFile("HomeScreenMobile.kt")
        assertTrue(home.contains("AppPreferences.getHomeBillboardTrailerDelayMs(context)"))
        assertTrue(home.contains("AppPreferences.getHomeBillboardTrailerMuted(context)"))
        assertFalse(home.contains("AppPreferences.getHeroTrailerAutoplay(context)"))
        assertFalse(home.contains("AppPreferences.getHeroTrailerDelayMs(context)"))
        assertFalse(home.contains("AppPreferences.getHeroTrailerMuted(context)"))
        assertFalse(home.contains("AppPreferences.getDetailTrailerAutoplay(context)"))
        assertFalse(home.contains("AppPreferences.getDetailTrailerDelayMs(context)"))
        assertFalse(home.contains("trailerAutoplay: Boolean"))
        assertFalse(home.contains("if (!trailerAutoplay) return@LaunchedEffect"))
    }

    @Test
    fun `home manager and TV Billboard section carry the billboard delay and mute controls`() {
        val dialog = mobileFile("HomeManagerDialogMobile.kt")
        assertTrue(dialog.contains("AppPreferences.HERO_TRAILER_DELAY_OPTIONS_MS.forEach"))
        assertTrue(dialog.contains("AppPreferences.setHomeBillboardTrailerDelayMs(context, ms)"))
        assertTrue(dialog.contains("AppPreferences.setHomeBillboardTrailerMuted(context, it)"))
        assertTrue(
            dialog.contains("label = \"Mute billboard trailer\"") ||
                dialog.contains("R.string.settings_mute_billboard_trailer")
        )
        assertFalse(dialog.contains("auto-play waits the hero-trailer delay; mute is in Settings"))
        assertFalse(dialog.contains("Deliberately no delay and no mute control"))

        val tv = read("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        assertTrue(
            tv.contains("Billboard trailer delay") ||
                tv.contains("R.string.settings_billboard_trailer_delay")
        )
        assertTrue(
            tv.contains("Mute billboard trailer") ||
                tv.contains("R.string.settings_mute_billboard_trailer")
        )
        assertTrue(tv.contains("AppPreferences.setHomeBillboardTrailerDelayMs(context, ms)"))
        assertTrue(tv.contains("AppPreferences.setHomeBillboardTrailerMuted(context, it)"))
        assertTrue(
            tv.contains("Auto-play waits the billboard trailer delay.") ||
                tv.contains("R.string.settings_auto_play_waits_the_billboard_trailer_delay")
        )
        assertFalse(tv.contains("Auto-play waits the hero-trailer delay; mute is in Settings"))

        val search = read("com/kennyb1201/kbstream/ui/settings/SettingsSearch.kt")
        assertTrue(search.contains("interface.billboard-trailer-delay"))
        assertTrue(search.contains("interface.billboard-trailer-muted"))
    }

    @Test
    fun `the mobile tree has no hero autoplay or delay getters`() {
        val mobileDir = File(sourceRoot, "com/kennyb1201/kbstream/ui/mobile")
        val files = mobileDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("mobile tree should contain Kotlin sources", files.isNotEmpty())
        files.forEach { file ->
            val text = file.readText()
            assertFalse(
                "${file.name} must not read getHeroTrailerAutoplay",
                text.contains("getHeroTrailerAutoplay")
            )
            assertFalse(
                "${file.name} must not read getHeroTrailerDelayMs",
                text.contains("getHeroTrailerDelayMs")
            )
        }
    }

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
