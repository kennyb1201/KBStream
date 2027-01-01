package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E (copy/strings truth, vocabulary, TalkBack, parity) contract pins. */
class IntroSkipBatchEContractTest {

    private val mpv = source("ui/player/MpvPlayerActivity.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")
    private val chrome = source("ui/player/PlayerChrome.kt")
    private val model = source("ui/player/IntroDbModel.kt")
    private val pip = source("ui/player/PipSupport.kt")
    private val reader = source("ui/player/ChapterReader.kt")
    private val rules = source("ui/player/IntroDbWideningRules.kt")
    private val lookup = source("ui/player/IntroDbLookup.kt")
    private val tvSettings = source("ui/settings/SettingsScreen.kt")
    private val mobileSettings = source("ui/mobile/SettingsScreenMobile.kt")
    private val en = resource("values/strings.xml")

    @Test
    fun `E1 settings copy states button-only rules, movies and external limit`() {
        // F1 split the bundled toggles into four truthful labels; E1's truth
        // rules still live in the copy.
        assertTrue(en.contains("Auto-skip intros"))
        assertTrue(en.contains("Auto-skip recaps"))
        assertTrue(en.contains("Auto-skip credits"))
        assertTrue(en.contains("Auto-skip outros"))
        assertTrue(en.contains("Recaps have their own toggle"))
        assertTrue(en.contains("AnimeSkip, Anime Skip, chapter guesses and low-confidence rows stay button-only."))
        assertTrue(en.contains("Works for movies and when autoplay is off; the external player checks segments once before hand-off."))
        // Phone carries the same truth, never the older one-line hiding of recaps.
        assertTrue(tvSettings.contains("R.string.settings_skip_intro_segments_when_a_matching_marker"))
        assertTrue(tvSettings.contains("R.string.settings_skip_recap_segments_automatically"))
        assertTrue(tvSettings.contains("R.string.settings_skip_outro_segments_automatically"))
        assertTrue(mobileSettings.contains("R.string.settings_skip_intro_segments_when_a_matching_marker"))
        assertTrue(mobileSettings.contains("R.string.settings_skip_recap_segments_automatically"))
        assertTrue(mobileSettings.contains("R.string.settings_skip_outro_segments_automatically"))
        val phoneIntro = stringValue("values/strings.xml", "settings_skip_intro_segments_when_a_matching_marker")
        val phoneCredits = stringValue("values/strings.xml", "settings_jump_to_the_next_episode_at_the")
        assertTrue(phoneIntro.contains("Recaps have their own toggle"))
        assertTrue(phoneCredits.contains("credits segments automatically"))
        assertFalse(phoneCredits.contains("outro segments"))
    }

    @Test
    fun `E2 wrong-timing disclosure and hint live in strings and both engines`() {
        assertTrue(en.contains("player_wrong_timing_confirm_aniskip"))
        assertTrue(en.contains("affects everyone"))
        assertTrue(en.contains("not retracted"))
        assertTrue(en.contains("90 days"))
        assertTrue(en.contains("settings_skip_wrong_timing_hint"))
        assertTrue(chrome.contains("internal fun wrongTimingConfirmMessage("))
        assertTrue(chrome.contains("IntroDbSource.AniSkip"))
        listOf(mpv, native).forEach { engine ->
            assertTrue(engine.contains("message = wrongTimingConfirmMessage(this, stamp)"))
            assertTrue(engine.contains("R.string.player_wrong_timing_hide_confirm"))
            assertFalse(engine.contains("confirmLabel = \"Hide\""))
        }
        assertTrue(tvSettings.contains("R.string.settings_skip_wrong_timing_hint"))
        assertTrue(mobileSettings.contains("R.string.settings_skip_wrong_timing_hint"))
    }

    @Test
    fun `E3 chapter vocabulary and chapter labels are resource-backed`() {
        val stamps = source("ui/player/ChapterSkipStamps.kt")
        assertTrue(stamps.contains("\"vorspann\" to IntroDbMarkerType.Intro"))
        assertTrue(stamps.contains("\"générique\" to IntroDbMarkerType.Credits"))
        assertTrue(stamps.contains("\"オープニング\" to IntroDbMarkerType.Intro"))
        assertTrue(stamps.contains("normalized.contains(\"opening credit\")"))
        assertTrue(reader.contains("R.string.player_chapter_number"))
        assertTrue(reader.contains("R.string.player_chapter_step"))
        assertFalse(reader.contains("\"Chapter \$"))
        assertFalse(reader.contains("\"\$label \$position/\$count\""))
    }

    @Test
    fun `E4 painted segment and chapter literals are extracted`() {
        assertFalse(model.contains("\"SKIP INTRO\""))
        assertFalse(model.contains("\"SKIP CREDITS\""))
        assertTrue(model.contains("R.string.player_skip_intro"))
        assertTrue(model.contains("internal fun IntroDbMarkerType.buttonLabel(context: Context)"))
        assertFalse(pip.contains("\"Next episode\","))
        assertFalse(pip.contains("\"Rewind 10 seconds\","))
        assertFalse(pip.contains("\"Forward 10 seconds\","))
        assertTrue(pip.contains("R.string.player_pip_action_skip"))
        listOf(mpv, native).forEach { engine ->
            assertFalse(engine.contains("\"Hide this "))
            assertTrue(engine.contains("matching.type.buttonLabel("))
            assertTrue(engine.contains("chapterStepDescription(this,"))
        }
        assertFalse(chrome.contains("contentDescription = rowText"))
        assertTrue(chrome.contains("contentDescription = announcement"))
    }

    @Test
    fun `E5 diagnostics carry write state and per-leg words only`() {
        assertTrue(rules.contains("append(\" write=\")"))
        assertTrue(rules.contains("legOutcomes.forEach"))
        assertTrue(rules.contains("partial-never-cached"))
        assertTrue(lookup.contains("write = writeWord"))
        assertTrue(lookup.contains("legOutcomes = result.legOutcomes"))
    }

    @Test
    fun `E6 TalkBack announces prompt, chapter rows and notice without focus steal`() {
        assertTrue(chrome.contains("fun setSkipIntro(label: String?, announcement: String? = null)"))
        assertTrue(chrome.contains("button.contentDescription = announcement ?: label"))
        assertTrue(chrome.contains("internal fun skipPromptAnnouncement("))
        assertTrue(chrome.contains("internal fun chapterRowAnnouncement("))
        assertTrue(mpv.contains("skipPromptAnnouncement(this, matching.type, matching.endMs)"))
        assertTrue(native.contains("btnSkipIntro.contentDescription = skipPromptAnnouncement("))
        assertTrue(chrome.contains("ACTION_DISMISS"))
        assertTrue(chrome.contains("host.onChromeSkipDismiss()"))
        val xml = resource("layout/player_chrome.xml")
        val notice = xml.substringAfter("@+id/chrome_skip_notice").substringBefore("/>")
        assertTrue(notice.contains("android:accessibilityLiveRegion=\"polite\""))
        assertTrue(notice.contains("android:importantForAccessibility=\"yes\""))
        assertTrue(notice.contains("android:focusable=\"false\""))
    }

    @Test
    fun `E7 FULL locales keep equal key counts and new strings carry placeholders`() {
        val locales = listOf("values", "values-es", "values-de", "values-ja", "values-fr")
        val keyPattern = Regex("<string name=\"([^\"]+)\"")
        val counts = locales.associateWith { locale ->
            keyPattern.findAll(resource("$locale/strings.xml")).map { it.groupValues[1] }.toSet()
        }
        val base = counts.getValue("values")
        locales.forEach { locale ->
            val keys = counts.getValue(locale)
            assertEquals("$locale key count must match English", base.size, keys.size)
            assertTrue("$locale missing keys", keys.containsAll(base))
        }
        val newKeys = listOf(
            "player_chapter_number",
            "player_chapter_step",
            "player_chapter_row_announcement",
            "player_chapter_row_untitled",
            "player_skip_prompt_announcement",
            "player_skip_intro",
            "player_skip_recap",
            "player_skip_outro",
            "player_skip_credits",
            "player_skip_preview",
            "player_skip_post_credits",
            "player_segment_intro",
            "player_segment_recap",
            "player_segment_outro",
            "player_segment_credits",
            "player_segment_preview",
            "player_segment_post_credits",
            "player_wrong_timing_confirm_message",
            "player_wrong_timing_confirm_aniskip",
            "player_wrong_timing_hide_confirm",
            "player_skip_prompt_dismiss",
            "player_pip_action_play",
            "player_pip_action_pause",
            "player_pip_action_next_episode",
            "player_pip_action_skip",
            "player_pip_action_rewind_10",
            "player_pip_action_forward_10",
            "settings_skip_wrong_timing_hint",
            "player_skipping_button_only_note"
        )
        val placeholder = Regex("%[0-9]+\\$[sd]")
        newKeys.forEach { key ->
            val english = stringValue("values/strings.xml", key)
            val expected = placeholder.findAll(english).map { it.value }.toSet()
            locales.forEach { locale ->
                val value = stringValue("$locale/strings.xml", key)
                assertTrue("$locale $key must not be blank", value.isNotBlank())
                assertEquals(
                    "$locale $key placeholder shape must match English",
                    expected,
                    placeholder.findAll(value).map { it.value }.toSet()
                )
            }
        }
    }

    private fun stringValue(relative: String, key: String): String {
        val xml = resource(relative)
        val match = Regex("<string name=\"${Regex.escape(key)}\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)
        assertTrue("missing string $key in $relative", match != null)
        return match!!.groupValues[1]
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun resource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val root = File(dir, "${prefix}src/main/res")
                if (root.isDirectory) {
                    val file = File(root, relative)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError("resource missing: $relative")
    }
}
