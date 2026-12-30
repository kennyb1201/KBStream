package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.sync.ProfileManager
import com.kennyb1201.kbstream.ui.settings.SettingsKidsLock
import com.kennyb1201.kbstream.ui.settings.SettingsSearchIndex
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch C (kids/scope): in-player global writes behind the B1 parent PIN,
 * Settings row classification, search anchors and pre-F scope copy truth.
 */
class KidsScopeBatchCContractTest {

    private val kid = ProfileManager.Profile(id = "kid", name = "Kid", kidsMaxAge = 7)
    private val adult = ProfileManager.Profile(id = "adult", name = "Adult")
    private val guest = ProfileManager.Profile(
        id = "guest",
        name = "Guest",
        guest = true,
        kidsMaxAge = 7
    )

    @Test
    fun `in-player global writes require a PIN only on kids profiles`() {
        PlayerKidsGateRules.GATED_WRITES.forEach { key ->
            assertTrue("$key must gate kids", PlayerKidsGateRules.requiresPin(kid, key))
            assertFalse("$key must not gate adults", PlayerKidsGateRules.requiresPin(adult, key))
            assertFalse("$key must not gate guest", PlayerKidsGateRules.requiresPin(guest, key))
            assertFalse("$key must not gate no profile", PlayerKidsGateRules.requiresPin(null, key))
        }
        listOf(
            PlayerKidsGateRules.KEY_BUFFER,
            PlayerKidsGateRules.KEY_AUTOPLAY_NEXT,
            PlayerKidsGateRules.KEY_TUNNELING,
            PlayerKidsGateRules.KEY_NIGHT_MODE,
            PlayerKidsGateRules.KEY_AUDIO_OUTPUT
        ).forEach { key ->
            assertTrue("$key must be in the classified row set", key in SettingsKidsLock.AUDIO_DISPLAY_ROW_KEYS)
        }
        // Session-only knobs stay free on kids.
        listOf("video.aspect-ratio", "playback.speed", "playback.subtitle-track").forEach { key ->
            assertFalse("$key is a session knob, not a global write", PlayerKidsGateRules.requiresPin(kid, key))
        }
    }

    @Test
    fun `Batch C2 audio and display rows are named into the B1 denominator`() {
        SettingsKidsLock.AUDIO_DISPLAY_ROW_KEYS.forEach { key ->
            val entry = SettingsSearchIndex.entryFor(key)
            assertNotNull("classified row $key has no Settings search entry", entry)
            assertTrue("classified row $key must gate kids", SettingsKidsLock.requiresPin(kid, key))
            assertFalse("classified row $key must not gate adults", SettingsKidsLock.requiresPin(adult, key))
            assertFalse("classified row $key must not gate guest", SettingsKidsLock.requiresPin(guest, key))
        }
        assertFalse(
            "Profiles remains the one B1 exception",
            SettingsKidsLock.requiresPin(kid, "integrations.profiles")
        )
    }

    @Test
    fun `dialogue boost, MPV video output and Dolby Vision are searchable on both surfaces`() {
        val cases = listOf(
            "video.dialogue-boost" to listOf("dialogue boost", "dialogue"),
            "playback.mpv-video-output" to listOf("mpv video output", "mpv vo"),
            "playback.dv-compat" to listOf("dolby vision", "dv mode")
        )
        cases.forEach { (key, queries) ->
            val entry = SettingsSearchIndex.entryFor(key)
            assertNotNull("$key missing from the search index", entry)
            assertNotNull("$key missing a TV anchor", entry!!.anchor)
            queries.forEach { query ->
                assertTrue(
                    "TV search '$query' must find $key",
                    SettingsSearchIndex.search(query, mobile = false).any { it.key == key }
                )
                assertTrue(
                    "mobile search '$query' must find $key",
                    SettingsSearchIndex.search(query, mobile = true).any { it.key == key }
                )
            }
        }
    }

    @Test
    fun `both players gate global writes at their helpers`() {
        val native = source("ui/player/NativePlayerActivity.kt")
        listOf(
            PlayerKidsGateRules.KEY_AUDIO_OUTPUT,
            PlayerKidsGateRules.KEY_BUFFER,
            PlayerKidsGateRules.KEY_TUNNELING,
            PlayerKidsGateRules.KEY_AUTOPLAY_NEXT,
            PlayerKidsGateRules.KEY_NIGHT_MODE
        ).forEach { key ->
            assertTrue(
                "Exo in-player global write $key must pass PlayerKidsGate",
                native.contains("playerKidsGate.gate(this, PlayerKidsGateRules.${ruleName(key)})")
            )
        }
        assertTrue(native.contains("settingsBufferAuto.setOnClickListener { chooseBufferMode(2) }"))
        assertTrue(native.contains("settingsBufferBalanced.setOnClickListener { chooseBufferMode(0) }"))
        assertTrue(native.contains("settingsBufferLow.setOnClickListener { chooseBufferMode(1) }"))
        assertTrue(native.contains("btnTunneling.setOnClickListener { chooseTunneling(!enableTunneling) }"))
        assertTrue(native.contains("btnAutoplay.setOnClickListener { chooseAutoplayNext(!autoPlayNext) }"))

        val mpv = source("ui/player/MpvPlayerActivity.kt")
        listOf(
            PlayerKidsGateRules.KEY_AUDIO_OUTPUT,
            PlayerKidsGateRules.KEY_NIGHT_MODE,
            PlayerKidsGateRules.KEY_BUFFER
        ).forEach { key ->
            assertTrue(
                "MPV in-player global write $key must pass PlayerKidsGate",
                mpv.contains("playerKidsGate.gate(this, PlayerKidsGateRules.${ruleName(key)})")
            )
        }
    }

    @Test
    fun `custom settings rows are gated and anchored on both surfaces`() {
        val tv = source("ui/settings/SettingsScreen.kt")
        listOf(
            "video.audio-decoder",
            "video.network-buffer",
            "video.tunneling",
            "video.pip",
            "video.aspect-ratio",
            "playback.mpv-video-output",
            "playback.dv-compat"
        ).forEach { key ->
            assertTrue(
                "TV row $key must use the shared kids gate",
                tv.contains("settingsKidsGate.gate(\"$key\")")
            )
        }
        assertTrue(tv.contains("kidsGate.gate(searchKey) { onSelect(value) }"))
        assertTrue(tv.contains("SettingsSearchIndex.entryForLabel(\"MPV video output\")"))
        assertTrue(tv.contains("SettingsSearchIndex.entryForLabel(\"Dolby Vision\")"))

        val dialogue = source("ui/settings/DialogueBoostRow.kt")
        assertTrue(dialogue.contains("SettingsSearchIndex.entryForLabel(\"Dialogue Boost\")"))
        assertTrue(dialogue.contains("kidsGate.gate(searchEntry?.key) { onLevelChange(next) }"))

        val mobile = source("ui/mobile/SettingsScreenMobile.kt")
        assertTrue(mobile.contains("kidsGate.gate(searchEntry?.key) { onSelect(value) }"))
        assertTrue(mobile.contains("kidsGate.gate(searchEntry?.key) { onLevelChange(next) }"))
        assertTrue(mobile.contains("searchKey = \"playback.mpv-video-output\""))
        assertTrue(mobile.contains("searchKey = \"playback.dv-compat\""))
        assertTrue(mobile.contains("SettingsSearchIndex.entryFor(\"video.dialogue-boost\")"))
    }

    @Test
    fun `pre-F audio and display row copy does not claim device-level scope`() {
        val strings = File(sourceRoot, "../res/values/strings.xml").canonicalFile.readText()
        val rowKeys = listOf(
            "settings_audio_output_auto_desc",
            "settings_audio_downmix_auto_desc",
            "settings_send_the_original_format_dolby_dts_to",
            "settings_always_decode_in_the_app_to_pcm",
            "settings_fold_5_1_7_1_into_stereo",
            "settings_keep_5_1_7_1_folds_into",
            "settings_even_out_loud_and_quiet_scenes_so",
            "settings_raise_the_volume_of_quiet_mixes_without",
            "dialogue_boost_caption",
            "settings_15s_60s_buffer_best_for_movies_series",
            "settings_2_5s_10s_buffer_best_for_live",
            "settings_auto_detects_iptv_vs_movies_series",
            "settings_a_v_sync_for_hdr_avr_setups",
            "settings_audio_decoder_device_only",
            "settings_only_built_in_hardware_decoders_most_compatible",
            "settings_hardware_when_available_falls_back_to_ffmpeg",
            "settings_audio_decoder_prefer_app",
            "settings_audio_ffmpeg_first_desc",
            "settings_mpv_video_output",
            "settings_which_video_output_mpv_opens_with_auto",
            "settings_pick_mpvs_video_output_try_mediacodec_if",
            "settings_handling_for_dolby_vision_files_on_tvs",
            "settings_chooses_by_your_display_dolby_vision_passthrough",
            "settings_dv_compat_all_description",
            "settings_default_aspect_ratio"
        )
        val deviceClaim = Regex(
            "(?i)\\b(device-level|device level|all viewing profiles|every viewing profile|" +
                "all user profiles|every user profile|device store|across profiles|whole device)\\b"
        )
        rowKeys.forEach { key ->
            val value = Regex("<string name=\"$key\">(.*?)</string>")
                .find(strings)?.groupValues?.get(1)
            assertNotNull("missing string resource $key", value)
            assertFalse(
                "pre-F row copy for $key claims device-level scope: $value",
                deviceClaim.containsMatchIn(value!!)
            )
        }
    }

    private fun ruleName(key: String): String = when (key) {
        PlayerKidsGateRules.KEY_AUDIO_OUTPUT -> "KEY_AUDIO_OUTPUT"
        PlayerKidsGateRules.KEY_BUFFER -> "KEY_BUFFER"
        PlayerKidsGateRules.KEY_TUNNELING -> "KEY_TUNNELING"
        PlayerKidsGateRules.KEY_AUTOPLAY_NEXT -> "KEY_AUTOPLAY_NEXT"
        PlayerKidsGateRules.KEY_NIGHT_MODE -> "KEY_NIGHT_MODE"
        else -> error("unknown player gate key: $key")
    }

    private val sourceRoot: File by lazy {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot, "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }
}
