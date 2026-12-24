package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch G tail contracts: G4 duration-aware intro lookup, G5 external subtitle
 * offer chain and honest drop copy, and G6 still-there reset on interaction.
 */
class PlayerTailG4G5G6ContractTest {

    private val projectRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/AndroidManifest.xml")
                if (candidate.isFile) return@lazy candidate.parentFile.parentFile.parentFile
            }
            dir = dir.parentFile
        }
        error("project root not found above ${System.getProperty("user.dir")}")
    }

    private fun source(relative: String): String {
        val file = File(projectRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val playerDir = "src/main/java/com/kennyb1201/kbstream/ui/player"

    @Test
    fun `G4 intro lookup retries once with the real duration on both internal engines`() {
        val native = source("$playerDir/NativePlayerActivity.kt")
        assertTrue(
            "Exo retries the duration-blind lookup at READY and tracks",
            native.contains("maybeLookupIntroDbWithDuration()") &&
                native.contains("if (exoPlayer?.duration?.takeIf { it > 0L } == null) return") &&
                native.contains("if (request == introDbLookupRequest) introDbStamps = stamps")
        )
        val mpv = source("$playerDir/MpvPlayerActivity.kt")
        assertTrue(
            "MPV retries the duration-blind lookup when its progress reports the length",
            mpv.contains("private fun maybeLookupIntroDbWithDuration()") &&
                mpv.contains("durationMs = duration\n        maybeLookupIntroDbWithDuration()") &&
                mpv.contains("if (request != introDbLookupRequest) return@launch")
        )
        val external = source("$playerDir/ExternalPlayerActivity.kt")
        val externalLookup = external.substringAfter("private fun startHandoff()")
            .substringBefore("private fun showHandoffCard(")
        assertTrue(
            "external first pass resolves the duration before asking the chain",
            externalLookup.indexOf("ensureDurationMs()") in
                0 until externalLookup.indexOf("IntroDbLookup.load(")
        )
        assertTrue(
            "external hand-off copy says intros and credits are checked once",
            source("src/main/res/values/strings.xml").contains(
                "<string name=\"player_external_audio_note\">External player chooses its own audio track and playback speed. Intro and credits are checked once before hand-off</string>"
            )
        )
    }

    @Test
    fun `G5 external handoff tries ranked addon offers and states what drops`() {
        val activity = source("$playerDir/ExternalPlayerActivity.kt")
        val resolve = activity.substringAfter("private suspend fun resolveHandoffSubtitle()")
            .substringBefore("private fun preferredSubtitleLanguage()")
        assertTrue(
            "ranked offers are tried in order before the OpenSubtitles fallback",
            resolve.contains("AutoSubtitleRules.rankAddonOffers(offers, preferred)") &&
                resolve.indexOf("for (offer in candidates)") in
                0 until resolve.indexOf("resolveOpenSubtitlesHandoffSubtitle(")
        )
        assertTrue(
            "a scheme-only hand-off tells the viewer the subtitle drops",
            activity.contains("subtitleDropped = subtitle is HandoffSubtitle.Resolved && !forwardsSubtitle") &&
                activity.contains("R.string.player_external_scheme_note")
        )
        val en = localeStrings("values")
        val es = localeStrings("values-es")
        val de = localeStrings("values-de")
        val ja = localeStrings("values-ja")
        listOf(en, es, de, ja).forEach { strings ->
            assertTrue(
                "hand-off copy states audio and playback speed drop for every locale",
                strings.getValue("player_external_audio_note").contains("speed") ||
                    strings.getValue("player_external_audio_note").contains("velocidad") ||
                    strings.getValue("player_external_audio_note").contains("geschwindigkeit", ignoreCase = true) ||
                    strings.getValue("player_external_audio_note").contains("再生速度")
            )
            assertTrue(
                "scheme drop note exists in every locale",
                strings.containsKey("player_external_scheme_note")
            )
        }
        assertEquals("G5 English audio note exact", en.getValue("player_external_audio_note"), "External player chooses its own audio track and playback speed. Intro and credits are checked once before hand-off")
    }

    @Test
    fun `G6 any player interaction resets the still-there count on all three engines`() {
        val chrome = source("$playerDir/PlayerChrome.kt")
        assertTrue(
            "one shared helper resets the autoplay count only when it is non-zero",
            chrome.contains("internal fun noteStillThereInteraction(context: Context)") &&
                chrome.contains("if (AppPreferences.getConsecutiveAutoplays(context) != 0)") &&
                chrome.contains("AppPreferences.resetConsecutiveAutoplays(context)")
        )
        listOf("NativePlayerActivity.kt", "MpvPlayerActivity.kt", "ExternalPlayerActivity.kt")
            .forEach { name ->
                val activity = source("$playerDir/$name")
                assertTrue(
                    "$name resets on touch and key interaction",
                    activity.contains("override fun onUserInteraction()") &&
                        activity.contains("super.onUserInteraction()") &&
                        activity.contains("noteStillThereInteraction(this)") &&
                        activity.contains("override fun dispatchKeyEvent(event: KeyEvent): Boolean") &&
                        activity.substringAfter("override fun dispatchKeyEvent(event: KeyEvent): Boolean")
                            .substringBefore("\n    }")
                            .contains("noteStillThereInteraction(this)")
                )
            }
    }

    private fun localeStrings(locale: String): Map<String, String> {
        val file = File(projectRoot, "src/main/res/$locale/strings.xml")
        assertTrue("missing strings file: $file", file.isFile)
        val regex = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        return regex.findAll(file.readText()).associate { m -> m.groupValues[1] to m.groupValues[2] }
    }
}
