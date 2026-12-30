package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.MpvAvailability
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch E — decoder truth + strings.
 *
 * Pure rules cover the decisions a JVM can exercise; the wiring checks read the
 * Activity/player sources the way this tree's other player contracts do (no
 * Android SDK or device is available locally).
 */
class BatchEPlaybackTruthContractTest {

    private val resDir: File by lazy { findDir("src/main/res") }
    private val sourceRoot: File by lazy { findDir("src/main/java") }

    private fun findDir(relative: String): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "$prefix$relative")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        error("$relative not found above ${System.getProperty("user.dir")}")
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun strings(locale: String): Map<String, String> {
        val file = File(resDir, "$locale/strings.xml")
        assertTrue("missing strings file: $file", file.isFile)
        val regex = Regex("<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        return regex.findAll(file.readText()).associate { m -> m.groupValues[1] to m.groupValues[2] }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    private fun facts(
        p5: Boolean = false,
        ffmpegVideo: Boolean = false,
        ffmpegAudio: Boolean = false,
        platformVideo: Boolean? = null,
        platformVideoHardware: Boolean? = null,
        platformVideoName: String? = null,
        audioMime: String? = null,
        platformAudio: Boolean? = null
    ) = RendererTruth.RendererFacts(
        p5PlanePresent = p5,
        ffmpegVideoPresent = ffmpegVideo,
        ffmpegAudioPresent = ffmpegAudio,
        platformVideoDecoderPresent = platformVideo,
        platformVideoDecoderHardware = platformVideoHardware,
        platformVideoDecoderName = platformVideoName,
        audioMime = audioMime,
        platformAudioDecoderPresent = platformAudio
    )

    // ── E2: actual renderer truth ──────────────────────────────────────────

    @Test
    fun `video kind follows the live renderer and selector facts`() {
        assertEquals(
            RendererTruth.VideoKind.P5_PLANE,
            RendererTruth.videoKind(
                facts(p5 = true, platformVideo = true, platformVideoHardware = true)
            )
        )
        assertEquals(
            RendererTruth.VideoKind.MEDIACODEC_HARDWARE,
            RendererTruth.videoKind(
                facts(ffmpegVideo = true, platformVideo = true, platformVideoHardware = true)
            )
        )
        assertEquals(
            RendererTruth.VideoKind.MEDIACODEC_SOFTWARE,
            RendererTruth.videoKind(
                facts(platformVideo = true, platformVideoHardware = false)
            )
        )
        assertEquals(
            RendererTruth.VideoKind.FFMPEG_SOFTWARE,
            RendererTruth.videoKind(facts(ffmpegVideo = true, platformVideo = false))
        )
        assertEquals(
            RendererTruth.VideoKind.UNKNOWN,
            RendererTruth.videoKind(facts(platformVideo = false, ffmpegVideo = false))
        )
    }

    @Test
    fun `audio kind reflects the session track and device-first fallback`() {
        assertEquals(
            RendererTruth.AudioKind.MEDIACODEC_HARDWARE,
            RendererTruth.audioKind(
                facts(
                    ffmpegAudio = true,
                    audioMime = "audio/ac-3",
                    platformAudio = true
                )
            )
        )
        assertEquals(
            RendererTruth.AudioKind.FFMPEG_SOFTWARE,
            RendererTruth.audioKind(
                facts(
                    ffmpegAudio = true,
                    audioMime = "audio/true-hd",
                    platformAudio = false
                )
            )
        )
        assertEquals(
            RendererTruth.AudioKind.UNKNOWN,
            RendererTruth.audioKind(facts(ffmpegAudio = true, audioMime = "audio/ac-3", platformAudio = null))
        )
        assertEquals(
            RendererTruth.AudioKind.UNKNOWN,
            RendererTruth.audioKind(facts(audioMime = null, platformAudio = true))
        )
    }

    @Test
    fun `tunnel skip names each real reason`() {
        assertNull(
            RendererTruth.tunnelSkipReason(
                enabled = false,
                live = true,
                tuningActive = true,
                frameRateMatchActive = true,
                ffmpegAudioPreferred = true
            )
        )
        assertEquals(
            RendererTruth.TunnelSkipReason.LIVE,
            RendererTruth.tunnelSkipReason(true, true, true, true, true)
        )
        assertEquals(
            RendererTruth.TunnelSkipReason.FFMPEG,
            RendererTruth.tunnelSkipReason(true, false, true, true, true)
        )
        assertEquals(
            RendererTruth.TunnelSkipReason.AFR,
            RendererTruth.tunnelSkipReason(true, false, true, true, false)
        )
        assertEquals(
            RendererTruth.TunnelSkipReason.TUNING,
            RendererTruth.tunnelSkipReason(true, false, true, false, false)
        )
        assertNull(RendererTruth.tunnelSkipReason(true, false, false, false, false))
        assertTrue(RendererTruth.tunneledEngaged(true, null))
        assertFalse(RendererTruth.tunneledEngaged(true, RendererTruth.TunnelSkipReason.AFR))
        assertFalse(RendererTruth.tunneledEngaged(false, null))
    }

    @Test
    fun `decoder line names the actual renderer`() {
        assertEquals(
            "Decoder: c2.qti.hevc.decoder (hardware)",
            RendererTruth.decoderLine(
                RendererTruth.VideoKind.MEDIACODEC_HARDWARE,
                "c2.qti.hevc.decoder"
            )
        )
        assertEquals(
            "Decoder: c2.qti.hevc.decoder (software)",
            RendererTruth.decoderLine(
                RendererTruth.VideoKind.MEDIACODEC_SOFTWARE,
                "c2.qti.hevc.decoder"
            )
        )
        assertEquals(
            "Decoder: FFmpeg software (libavcodec)",
            RendererTruth.decoderLine(RendererTruth.VideoKind.FFMPEG_SOFTWARE, null)
        )
        assertTrue(
            RendererTruth.decoderLine(RendererTruth.VideoKind.P5_PLANE, null)
                ?.contains("P5 raw-plane") == true
        )
        assertNull(RendererTruth.decoderLine(RendererTruth.VideoKind.UNKNOWN, "x"))
        assertNull(
            RendererTruth.decoderLine(RendererTruth.VideoKind.MEDIACODEC_HARDWARE, null)
        )
    }

    @Test
    fun `INFO engine and decoder wiring reads live renderers and session tunnel state`() {
        val native = source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val stats = source("com/kennyb1201/kbstream/ui/player/RendererTruth.kt")
        assertTrue(stats.contains("fun videoKind(facts: RendererFacts)"))
        assertTrue(stats.contains("fun audioKind(facts: RendererFacts)"))
        assertTrue(stats.contains("fun tunnelSkipReason("))
        assertTrue(native.contains("val rendererFacts = rendererFacts(selectedVideoFormat)"))
        assertTrue(native.contains("engineLabel(rendererFacts)"))
        assertTrue(native.contains("RendererTruth.decoderLine("))
        assertTrue(native.contains("RendererTruth.tunnelSkipReason("))
        assertTrue(native.contains("audioTunnelSkipReason"))
        assertTrue(native.contains("R.string.player_engine_tunneled"))
        assertTrue(native.contains("R.string.player_engine_tunnel_skipped"))
        assertTrue(native.contains("R.string.player_engine_tunnel_skip_afr"))
        assertTrue(native.contains("R.string.player_engine_tunnel_skip_ffmpeg"))
        assertTrue(native.contains("R.string.player_engine_tunnel_skip_live"))
        assertTrue(native.contains("R.string.player_engine_tunnel_skip_tuning"))
        assertFalse(
            "the engine line must not be hardcoded from the audio decoder pref",
            native.contains("appendAudioEngineLabel")
        )
    }

    // ── E4: libmpv unavailable memory ──────────────────────────────────────

    @Test
    fun `libmpv unavailability is versioned and re-probed after an update`() {
        assertFalse(MpvAvailability.unavailable(null, 10))
        assertFalse(MpvAvailability.unavailable(9, 10))
        assertTrue(MpvAvailability.unavailable(10, 10))
        assertTrue(MpvAvailability.unavailable(null, 10, processFailed = true))
        assertTrue(MpvAvailability.unavailable(10, 10, processFailed = true))
    }

    @Test
    fun `dead libmpv is recorded, auto-crosses once, and blocks every routing arm`() {
        val view = source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        val mpv = source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val native = source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val engine = source("com/kennyb1201/kbstream/data/player/PlayerEngine.kt")
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")

        assertTrue(prefs.contains("KEY_MPV_UNAVAILABLE_VERSION"))
        assertTrue(prefs.contains("fun getMpvUnavailableVersion("))
        assertTrue(prefs.contains("fun setMpvUnavailableVersion("))
        assertTrue(prefs.contains("fun clearMpvUnavailableVersion("))
        assertTrue(engine.contains("fun isMpvAvailable(context: Context? = null): Boolean"))
        assertTrue(engine.contains("MpvAvailability.isAvailable(context)"))
        assertTrue(engine.contains("if (!isMpvAvailable(context)) return false"))
        assertTrue(engine.contains("isMpvAvailable(context) && AppPreferences.getMpvForAnime(context)"))
        assertTrue(engine.contains("isMpvAvailable(context) && AppPreferences.getMpvFor24Fps1080(context)"))
        assertTrue(
            "fallback routing also checks mpv availability before the selected engine",
            engine.contains("isMpvAvailable(context) &&\n            selected(context) != AppPreferences.PLAYER_ENGINE_EXO_ONLY")
        )

        assertTrue(
            "create catch records the unavailable stamp",
            view.substringAfter("MpvBackend.create(context.applicationContext)").substringBefore("// applyOptions()")
                .contains("MpvAvailability.recordUnavailable(context)")
        )
        assertTrue(view.contains("MpvAvailability.recordAvailable(context)"))
        assertTrue(
            "the MPV activity auto-crosses once with an honest notice",
            mpv.contains("MpvAvailability.isAvailable(this)") &&
                mpv.contains("crossEngineAllowed()") &&
                mpv.contains("switchToExoPlayer(") &&
                mpv.contains("player_toast_mpv_unavailable_exo") &&
                mpv.contains("private fun switchToExoPlayer(manual: Boolean = false, toastMessage: String? = null)")
        )
        assertTrue(
            "Native handoff and switch doors refuse dead libmpv",
            native.contains("if (!PlayerEngine.isMpvAvailable(this)) return false") &&
                native.contains("!PlayerEngine.isMpvAvailable(this) -> getString(R.string.player_switch_no_mpv)") &&
                native.contains("PlayerEngine.isMpvAvailable(this) &&") &&
                mpv.contains("R.string.settings_mpv_engine_unavailable")
        )
    }

    // ── E5: MPV hwdec stored + scoped + embed pin ──────────────────────────

    @Test
    fun `hwdec chain resolves by stored choice and embed pins hardware`() {
        assertEquals(MpvHwdecRules.HW, MpvHwdecRules.resolve(true, AppPreferences.MPV_VO_GPU_NEXT))
        assertEquals(MpvHwdecRules.SW, MpvHwdecRules.resolve(false, AppPreferences.MPV_VO_GPU_NEXT))
        assertEquals(
            MpvHwdecRules.EMBED,
            MpvHwdecRules.resolve(false, AppPreferences.MPV_VO_MEDIACODEC_EMBED)
        )
        assertEquals(
            MpvHwdecRules.EMBED,
            MpvHwdecRules.resolve(true, AppPreferences.MPV_VO_MEDIACODEC_EMBED)
        )
        assertTrue(MpvHwdecRules.isHardware(MpvHwdecRules.HW))
        assertTrue(MpvHwdecRules.isHardware(MpvHwdecRules.EMBED))
        assertFalse(MpvHwdecRules.isHardware(MpvHwdecRules.SW))
    }

    @Test
    fun `MPV hardware choice is stored pre-init and survives sessions`() {
        val view = source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        val mpv = source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")
        val prefs = source("com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        val sync = source("com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")

        assertTrue(prefs.contains("KEY_MPV_HWDEC_ENABLED = \"mpv_hwdec_enabled\""))
        assertTrue(prefs.contains("fun getMpvHardwareDecoding(context: Context): Boolean"))
        assertTrue(prefs.contains("fun setMpvHardwareDecoding(context: Context, enabled: Boolean)"))
        assertTrue(sync.contains("\"mpv_hwdec_enabled\""))

        val preInit = mpv.substringAfter("fun onCreate").substringBefore("if (!view.initialize()) return")
        assertTrue(
            "the stored choice is handed over before initialize()",
            preInit.contains("view.setHardwareDecoding(AppPreferences.getMpvHardwareDecoding(this))")
        )
        assertTrue(
            "the panel writes the stored preference before applying",
            mpv.substringAfter("internal fun chooseHardwareDecoding")
                .substringBefore("fun forgetThisTitle")
                .let {
                    it.contains("AppPreferences.setMpvHardwareDecoding(this, enabled)") &&
                        it.contains("surface?.setHardwareDecoding(enabled)")
                }
        )
        assertTrue(
            "pre-init setHardwareDecoding stores the choice and returns before runtime calls",
            view.substringAfter("fun setHardwareDecoding(enabled: Boolean) {")
                .substringBefore("fun isHardwareDecoding()")
                .let {
                    it.contains("hardwareDecodingEnabled = enabled") &&
                        it.contains("if (!initialized) return")
                }
        )
        assertTrue(
            "applyOptions resolves the chain from the stored choice and vo",
            view.contains("hwdecValue = MpvHwdecRules.resolve(hardwareDecodingEnabled, vo.vo)") &&
                view.contains("MpvBackend.setOptionString(\"hwdec\", hwdecValue)")
        )
        assertTrue(
            "the embed output hides the Software pill",
            source("com/kennyb1201/kbstream/ui/player/MpvSettingsSection.kt")
                .contains("val softwareUnavailable = activity.videoOutputIsMediaCodecEmbed()") &&
                view.contains("fun isHardwareDecoding(): Boolean = MpvHwdecRules.isHardware(hwdecValue)")
        )
    }

    // ── E1: track-aware decoder classification wiring ──────────────────────

    @Test
    fun `audio failure never enters DV strip and copy names the failing track`() {
        val native = source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        val rules = source("com/kennyb1201/kbstream/ui/player/PlaybackRecoveryRules.kt")
        val helpers = source("com/kennyb1201/kbstream/ui/player/PlayerFormatHelpers.kt")

        assertTrue(rules.contains("enum class DecoderTrackKind { VIDEO, AUDIO, UNKNOWN }"))
        assertTrue(rules.contains("fun decoderTrackKind("))
        assertTrue(helpers.contains("isVideoTrack: Boolean = true"))
        assertTrue(
            "the error site passes both mime hints",
            native.contains("audioMimeHint = exoPlayer?.audioFormat?.sampleMimeType") &&
                native.contains("videoMimeHint = streamMimeType")
        )
        assertTrue(
            "DV refusal is gated on a video-track failure",
            native.contains("isVideoTrack = videoDecoderFailure")
        )
        assertTrue(
            "the DV strip branch requires a video decoder failure",
            native.contains("decoderFailure &&\n                videoDecoderFailure &&")
        )
        assertTrue(
            "the copy names the failing track kind",
            native.contains("R.string.player_error_track_cannot_decode") &&
                native.contains("R.string.player_error_track_kind_audio") &&
                native.contains("R.string.player_error_track_kind_video") &&
                native.contains("R.string.player_error_track_kind_unknown")
        )
        assertTrue(
            "MPV rescue handoff still exists",
            native.contains("private fun handOffToMpv(") &&
                native.contains("MpvPlayerActivity.FALLBACK_REASON_DECODER")
        )
    }

    // ── E3/E6/E7: copy fences, option lists, locale parity ────────────────

    @Test
    fun `prefer app copy is device-first and DV copy fences ExoPlayer and libplacebo`() {
        val en = strings("values")
        val preferApp = en.getValue("settings_audio_decoder_prefer_app")
        assertFalse(preferApp.contains("Prefer app", ignoreCase = true))
        assertFalse(en.getValue("settings_audio_ffmpeg_first_desc").contains("FFmpeg audio first", ignoreCase = true))
        assertFalse(en.getValue("settings_audio_ffmpeg_first_desc").contains("FFmpeg audio", ignoreCase = true))
        assertTrue(en.getValue("settings_audio_ffmpeg_first_desc").contains("Device decoders"))
        assertTrue(en.getValue("settings_prefer_app_decoding_for_formats_the_device").contains("Device decoders"))

        val dvFenceKeys = listOf(
            "settings_chooses_by_your_display_dolby_vision_passthrough",
            "settings_play_files_exactly_as_provided_device_must",
            "settings_dv_compat_all_description",
            "settings_strip_all_strips_every_profile_the_p5",
            "settings_remove_st_2094_40_hdr10_metadata_from",
            "settings_remove_st_2094_40_hdr10_metadata_plain",
            "settings_drop_hdr10_dynamic_metadata_for_players_that",
            "settings_player_mpv_description",
            "settings_which_engine_opens_a_title_exoplayer_drives",
            "settings_none_passes_everything_through_the_p5_hdr10",
            "settings_p5_color_correction_has_no_separate_switch",
            "settings_strips_profile_5_ictcp_to_hdr10_and",
            "settings_dv_p5_ignored_in_strip_all",
            "settings_dv_p5_conversion_desc"
        )
        dvFenceKeys.forEach { key ->
            val copy = en[key] ?: error("missing DV copy $key")
            assertTrue("$key must fence DV to ExoPlayer", copy.contains("ExoPlayer only"))
            assertTrue("$key must name libplacebo for MPV", copy.contains("libplacebo"))
        }
        assertTrue(en.getValue("settings_dv_compat_all_description").contains("MPV does not honor Strip All"))
        assertTrue(en.getValue("settings_strip_all_strips_every_profile_the_p5").contains("MPV does not honor Strip All"))
        assertTrue(en.getValue("settings_which_video_output_mpv_opens_with_auto").contains("MediaCodec"))
        assertTrue(en.getValue("settings_which_video_output_mpv_opens_with_auto").contains("hardware decoding"))
        assertFalse(en.getValue("streams_ceiling_notice").contains("Every source"))
        assertTrue(en.getValue("streams_ceiling_notice").contains("unknown size"))
    }

    @Test
    fun `hardcoded option lists and panel labels are gone`() {
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
        val tv = source("com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt")
        val playerPanel = source("com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt")
        val mpvPanel = source("com/kennyb1201/kbstream/ui/player/MpvSettingsSection.kt")
        val mpvView = source("com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt")
        val rules = source("com/kennyb1201/kbstream/ui/player/AudioOutputRules.kt")
        val tuning = source("com/kennyb1201/kbstream/ui/player/PlayerAudioTuning.kt")
        val bridge = source("com/kennyb1201/kbstream/ui/player/PlayerTrackBridge.kt")

        assertFalse(mobile.contains("\"ExoPlayer\" to AppPreferences.PLAYER_ENGINE_EXO"))
        assertFalse(tv.contains("AppPreferences.PLAYER_ENGINE_EXO to \"ExoPlayer\""))
        assertFalse(mobile.contains("\"Device only\" to AppPreferences.AUDIO_DECODER_DEVICE_ONLY"))
        assertFalse(mobile.contains("\"Auto\" to AppPreferences.MPV_VO_AUTO"))
        assertFalse(tv.contains("AppPreferences.MPV_VO_AUTO to \"Auto\""))
        assertFalse(mobile.contains("\"Fit\" to 0"))
        assertFalse(tv.contains("listOf(\"Fit\", \"Zoom\", \"Fill\""))
        assertFalse(mobile.contains("\"Balanced (4K-ready)\" to 0"))
        assertFalse(mobile.contains("\"Auto\" to AutoPlayQuality.CAP_AUTO"))
        assertFalse(tv.contains("\"Auto\" to AutoPlayQuality.CAP_AUTO"))
        assertFalse(mobile.contains("\"Small\" to 0"))
        assertFalse(mobile.contains("\"Straight\" to 0"))
        assertFalse(mobile.contains("\"List\" to 0"))
        assertFalse(mobile.contains("\"Subtle\" to 1"))
        assertTrue(mobile.contains("R.string.settings_poster_size_small"))
        assertTrue(mobile.contains("R.string.settings_episode_layout_rail"))
        assertTrue(playerPanel.contains("inheritedLanguageSummary(context)"))
        assertTrue(mpvPanel.contains("R.string.player_listed_once"))
        assertTrue(bridge.contains("R.string.player_language_memory_audio"))
        assertTrue(mobile.contains("PlayerAudioTuning.audioOutputOptions(context)"))
        assertTrue(tv.contains("PlayerAudioTuning.audioOutputOptions(context)"))
        assertTrue(mobile.contains("PlayerTrackBridge.localizedLanguageOptions(context)"))
        assertTrue(tv.contains("R.string.player_language_auto"))

        assertTrue(tuning.contains("fun audioOutputOptions(context: Context)"))
        assertTrue(bridge.contains("fun localizedLanguageOptions("))
        assertFalse(rules.contains("BUFFER_DEFERRAL_NOTE"))
        assertTrue(playerPanel.contains("R.string.player_offset_minus_5s"))
        assertTrue(mpvPanel.contains("R.string.player_offset_minus_5s"))
        assertFalse(playerPanel.contains("listOf(\"-5s\" to -5_000"))
        assertFalse(mpvPanel.contains("listOf(\"-5s\" to -5_000"))
        assertTrue(mpvPanel.contains("R.string.player_buffer_deferral_note"))
        assertFalse(mpvView.contains("The MPV engine could not start on this device."))
        assertFalse(mpvView.contains("The video layer could not be attached on this device."))
        assertTrue(mpvView.contains("R.string.player_mpv_engine_start_failed"))
        assertTrue(mpvView.contains("R.string.player_mpv_surface_attach_failed"))
    }

    @Test
    fun `all four full locales have identical keys and placeholder parity`() {
        val locales = listOf("values", "values-es", "values-de", "values-ja")
        val maps = locales.associateWith { strings(it) }
        val base = maps.getValue("values")
        val required = listOf(
            "player_error_track_kind_audio",
            "player_error_track_kind_video",
            "player_error_track_kind_unknown",
            "player_error_track_cannot_decode",
            "player_engine_video_hardware",
            "player_engine_video_software",
            "player_engine_video_ffmpeg",
            "player_engine_video_p5",
            "player_engine_audio_hardware",
            "player_engine_audio_ffmpeg",
            "player_engine_p5_color",
            "player_engine_tunneled",
            "player_engine_tunnel_skipped",
            "player_engine_tunnel_skip_afr",
            "player_engine_tunnel_skip_ffmpeg",
            "player_engine_tunnel_skip_live",
            "player_engine_tunnel_skip_tuning",
            "player_engine_texture_surface",
            "player_buffer_deferral_note",
            "player_toast_mpv_unavailable_exo",
            "player_mpv_engine_start_failed",
            "player_mpv_surface_attach_failed",
            "settings_mpv_engine_unavailable",
            "settings_engine_exoplayer",
            "settings_engine_exoplayer_only",
            "settings_engine_mpv",
            "settings_engine_external",
            "settings_mpv_vo_auto",
            "settings_mpv_vo_gpu",
            "settings_mpv_vo_mediacodec",
            "settings_mpv_vo_vulkan",
            "settings_dv_mode_auto",
            "settings_dv_mode_none",
            "settings_dv_mode_strip_all",
            "settings_quality_cap_auto",
            "settings_quality_cap_4k",
            "settings_quality_cap_1080p",
            "settings_quality_cap_720p",
            "settings_aspect_fit",
            "settings_aspect_zoom",
            "settings_aspect_fill",
            "settings_aspect_16_9",
            "settings_aspect_4_3",
            "settings_buffer_auto",
            "settings_buffer_balanced_short",
            "settings_buffer_low_short",
            "player_audio_output_auto",
            "player_audio_output_passthrough",
            "player_audio_output_decode",
            "player_language_auto",
            "player_offset_minus_5s",
            "player_offset_minus_500ms",
            "player_offset_zero_plain",
            "player_offset_plus_500ms",
            "player_offset_plus_5s"
        )
        required.forEach { key ->
            assertTrue("English is missing $key", base.containsKey(key))
            locales.drop(1).forEach { locale ->
                val map = maps.getValue(locale)
                assertTrue("$locale is missing $key", map.containsKey(key))
                assertTrue("$locale has blank $key", map.getValue(key).isNotBlank())
                assertEquals(
                    "$locale placeholder mismatch for $key",
                    placeholders(base.getValue(key)),
                    placeholders(map.getValue(key))
                )
            }
        }
        locales.drop(1).forEach { locale ->
            val map = maps.getValue(locale)
            assertEquals("$locale key drift (missing)", emptySet<String>(), base.keys - map.keys)
            assertEquals("$locale key drift (extra)", emptySet<String>(), map.keys - base.keys)
        }
    }
}
