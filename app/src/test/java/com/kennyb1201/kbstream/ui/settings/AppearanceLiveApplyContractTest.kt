package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance Batch A live-apply sweep.
 *
 * The denominator is the whole appearance handler set on both surfaces: accent,
 * custom, Dynamic, AMOLED, Pure, edge, border, size, landscape, spotlight,
 * HDR dim, Night, 24h. A theme-only handler that writes its pref without
 * `refreshThemeMirrors` leaves the screen stale until a relaunch/profile/accent
 * tap; that fails here. Every other handler funnels through a setter that
 * publishes to the live display-pref revision (syncDisplayPrefsBlob or
 * notifyDisplayPrefChanged), so the UI observes it on the same visit.
 */
class AppearanceLiveApplyContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing function: $signature", start >= 0)
        val open = source.indexOf('{', start + signature.length)
        assertTrue("missing body for $signature", open >= 0)
        var depth = 0
        for (i in open until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
        }
        throw AssertionError("unbalanced function body: $signature")
    }

    /** Every occurrence of [needle] must see [required] in the next [window] chars. */
    private fun everyOccurrenceFollowedBy(
        text: String,
        needle: String,
        required: String,
        window: Int = 800
    ): Boolean {
        var index = text.indexOf(needle)
        if (index < 0) return false
        while (index >= 0) {
            val end = minOf(text.length, index + window)
            if (!text.substring(index, end).contains(required)) return false
            index = text.indexOf(needle, index + needle.length)
        }
        return true
    }

    private val prefs by lazy { source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt") }
    private val tv by lazy { source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt") }
    private val phone by lazy { source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt") }
    private val mobileTheme by lazy { source("com/kennyb1201/kbstream/ui/theme/MobileTheme.kt") }
    private val chromeTheme by lazy { source("com/kennyb1201/kbstream/ui/player/PlayerChromeTheme.kt") }
    private val native by lazy { source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val mpv by lazy { source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt") }
    private val screensaverHost by lazy { source("com/kennyb1201/kbstream/ui/screensaver/ScreensaverHost.kt") }

    private val themeMirrorHandlers = listOf(
        "setAccentIndex",
        "setCustomAccent",
        "setDynamicColor",
        "setAmoledBlack",
        "setPureBlackSurface"
    )

    @Test
    fun `every theme mirror handler refreshes live on both surfaces`() {
        listOf("TV" to tv, "phone" to phone).forEach { (surface, text) ->
            themeMirrorHandlers.forEach { setter ->
                if (setter == "setDynamicColor" && surface == "TV") return@forEach
                assertTrue(
                    "$surface $setter handler writes its pref without refreshThemeMirrors",
                    everyOccurrenceFollowedBy(
                        text,
                        "AppPreferences.$setter(",
                        "refreshThemeMirrors(context)"
                    )
                )
            }
        }
        // The per-occurrence sweep above already covers AMOLED/Pure on both
        // surfaces; the mirror-writer itself is pinned by ThemeAccentTest.
    }

    @Test
    fun `24h pref is written before the blob publishes`() {
        val body = functionBody(prefs, "fun setUse24HourClock(")
        val write = body.indexOf("putBoolean(KEY_USE_24H_CLOCK, enabled)")
        val publish = body.indexOf("syncDisplayPrefsBlob(context)")
        assertTrue("24h setter must write the pref", write >= 0)
        assertTrue("24h setter must publish the display blob", publish >= 0)
        assertTrue("the published blob must not be one edit stale", write < publish)
    }

    @Test
    fun `every appearance setter publishes a live change`() {
        val liveSetters = listOf(
            // accent, custom, AMOLED, Pure (Dynamic is device-local + mirrored)
            "setAccentIndex",
            "setCustomAccent",
            "setAmoledBlack",
            "setPureBlackSurface",
            // geometry / spotlight
            "setPosterEdge",
            "setPosterBorderStrength",
            "setPosterSize",
            "setLandscapePosters",
            "setHomeLayout",
            "setHomeCardExpandMs",
            // player appearance
            "setHdrChromeDim",
            "setHdrChromeDimLevel",
            "setAudioNightMode",
            // clock
            "setUse24HourClock"
        )
        liveSetters.forEach { setter ->
            val body = functionBody(prefs, "fun $setter(")
            assertTrue(
                "$setter must publish through syncDisplayPrefsBlob or notifyDisplayPrefChanged",
                body.contains("syncDisplayPrefsBlob(context)") ||
                    body.contains("notifyDisplayPrefChanged()")
            )
        }
        // Dynamic is device-local (Batch F4) and uses the live mirror path instead.
        assertTrue(
            "Dynamic is device-local, stored per device and mirrored live",
            functionBody(prefs, "fun setDynamicColor(")
                .contains("writeDevicePref(context, KEY_DYNAMIC_COLOR, enabled)")
        )
    }

    @Test
    fun `the denominator reaches both settings surfaces`() {
        val tvSetters = listOf(
            "setAccentIndex",
            "setCustomAccent",
            "setAmoledBlack",
            "setPureBlackSurface",
            "setPosterEdge",
            "setPosterBorderStrength",
            "setPosterSize",
            "setLandscapePosters",
            "setHomeLayout", // spotlight (TV-only Home layout)
            "setHdrChromeDim",
            "setHdrChromeDimLevel",
            "setAudioNightMode",
            "setUse24HourClock"
        )
        tvSetters.forEach { setter ->
            assertTrue("TV appearance handler missing: $setter", tv.contains("AppPreferences.$setter("))
        }
        val phoneSetters = listOf(
            "setAccentIndex",
            "setCustomAccent",
            "setDynamicColor",
            "setAmoledBlack",
            "setPureBlackSurface",
            "setPosterEdge",
            "setPosterBorderStrength",
            "setPosterSize",
            "setLandscapePosters",
            "setHdrChromeDim",
            "setHdrChromeDimLevel",
            "setAudioNightMode",
            "setUse24HourClock"
        )
        phoneSetters.forEach { setter ->
            assertTrue("phone appearance handler missing: $setter", phone.contains("AppPreferences.$setter("))
        }
        // Phone has no Home layout / Spotlight row (TV-only surface); nothing to wire.
        assertFalse("phone must not grow a dead TV-only Spotlight handler", phone.contains("setHomeLayout("))
    }

    @Test
    fun `phone M3 scheme keys include Pure Black and every scheme input`() {
        assertTrue(
            "non-dynamic scheme must rebuild on Pure Black",
            mobileTheme.contains("remember(dynamic, amoled, pureBlack, KBAccent)")
        )
        assertTrue(
            "dynamic scheme must rebuild on Pure Black too",
            mobileTheme.contains("remember(context, amoled, pureBlack, wallpaperRevision)")
        )
        assertTrue(
            "Pure Black state must be read for the keys",
            mobileTheme.contains("val pureBlack = kbPureBlackSurfaceState.value")
        )
    }

    @Test
    fun `A5 scrub hints are themed and late rows retint`() {
        listOf("Native" to native, "MPV" to mpv).forEach { (engine, text) ->
            assertFalse("$engine still has the navy scrub plate", text.contains("0xCC14181E"))
            assertTrue(
                "$engine scrub hint must use the themed plate",
                text.contains("themedScrubHintBackground(this@")
            )
            assertTrue(
                "$engine scrub hint must carry the retint tag",
                text.contains("tag = SCRUB_HINT_PLATE_TAG")
            )
        }
        assertTrue(native.contains("refillPlayerChrome(tv)"))
        assertTrue(mpv.contains("refillPlayerChrome(hint)"))
        assertTrue(
            "retint walk must recognise the late-built hint plate",
            chromeTheme.contains("if (view.tag == SCRUB_HINT_PLATE_TAG)") &&
                chromeTheme.contains("view.background = themedScrubHintBackground(context)")
        )
        assertTrue(
            "hint plate uses surface + accent tokens",
            chromeTheme.contains("playerPanelSurfaceColor(context)") &&
                chromeTheme.contains("themeAccentColor(context)")
        )
    }

    @Test
    fun `A4 screensaver host already observes its own settings live`() {
        assertTrue(
            "host collects the live screensaver settings snapshot",
            screensaverHost.contains("AppPreferences.observeScreensaverSettings(context).collect")
        )
        assertTrue(
            "settings writes the same keys the host observes",
            prefs.contains("fun observeScreensaverSettings(context: Context): Flow<ScreensaverSettings>")
        )
    }
}
