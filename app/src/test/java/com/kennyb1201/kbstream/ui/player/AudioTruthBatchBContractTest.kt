package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B (playback engine / display): audio truth.
 *
 * The pure decision table is tested directly; the wiring in both engines,
 * both panels, the INFO formatters and the synced-Night observer is pinned
 * from source, the same way the other player contracts in this tree work.
 */
class AudioTruthBatchBContractTest {

    // ── Pure audio-path truth ───────────────────────────────────────────────

    @Test
    fun `Auto neutral is passthrough and Auto tuning restates to decode`() {
        val neutralPath = AudioOutputRules.path(
            outputMode = PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
            decodedToPcm = false,
            bitstreamCapable = true
        )
        assertEquals(AudioOutputRules.Path.PASSTHROUGH, neutralPath)
        assertEquals("passthrough engaged", AudioOutputRules.pathText(neutralPath))
        assertEquals(
            "passthrough path",
            AudioOutputRules.tuningBypassReason(
                PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
                nightMode = false,
                path = neutralPath
            )
        )

        assertTrue(
            AudioOutputRules.shouldRestateAudioChain(
                decoding = true,
                tunneled = false,
                bitstreamCapable = true,
                tunnelEligible = false
            )
        )
        val decodePath = AudioOutputRules.path(
            outputMode = PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
            decodedToPcm = true,
            bitstreamCapable = true
        )
        assertEquals(AudioOutputRules.Path.DECODE, decodePath)
        assertEquals("decode engaged", AudioOutputRules.pathText(decodePath))
        assertNull(
            AudioOutputRules.tuningBypassReason(
                PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
                nightMode = false,
                path = decodePath
            )
        )
    }

    @Test
    fun `explicit Passthrough is a disclosed bypass and never silently decodes`() {
        val path = AudioOutputRules.path(
            outputMode = PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
            decodedToPcm = false,
            bitstreamCapable = true
        )
        assertEquals(AudioOutputRules.Path.PASSTHROUGH, path)
        assertTrue(
            AudioOutputRules.tuningBypassed(
                PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                nightMode = false,
                path = path
            )
        )
        assertEquals(
            "explicit Passthrough",
            AudioOutputRules.tuningBypassReason(
                PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                nightMode = false,
                path = path
            )
        )
        assertTrue(
            "a tuning write in explicit Passthrough still requires passthrough, so no decode edge exists",
            !AudioOutputRules.requiresDecode(
                PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                tuningNeutral = false,
                nightMode = false
            )
        )
        assertTrue(
            "leaving a decoded session for Auto neutral hands the bitstream back",
            AudioOutputRules.shouldRestateAudioChain(
                decoding = false,
                tunneled = false,
                bitstreamCapable = true,
                tunnelEligible = false
            )
        )
        assertTrue(
            "a tunneled session must come off the tunnel, never stay bypassed",
            AudioOutputRules.shouldRestateAudioChain(
                decoding = true,
                tunneled = true,
                bitstreamCapable = true,
                tunnelEligible = true
            )
        )
    }

    @Test
    fun `Night outranks explicit Passthrough and forces decode`() {
        assertTrue(
            AudioOutputRules.requiresDecode(
                PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                tuningNeutral = true,
                nightMode = true
            )
        )
        val path = AudioOutputRules.path(
            outputMode = PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
            decodedToPcm = true,
            bitstreamCapable = true
        )
        assertEquals(AudioOutputRules.Path.DECODE, path)
        assertNull(
            AudioOutputRules.tuningBypassReason(
                PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                nightMode = true,
                path = path
            )
        )
    }

    @Test
    fun `AAC is never described as passthrough material`() {
        assertFalse(AudioOutputRules.isBitstreamCapable("aac"))
        assertFalse(AudioOutputRules.isBitstreamCapable("audio/mp4a-latm"))
        assertFalse(AudioOutputRules.isBitstreamCapable("mp3"))
        assertFalse(AudioOutputRules.isBitstreamCapable("flac"))
        assertFalse(AudioOutputRules.isBitstreamCapable("opus"))
        assertFalse(AudioOutputRules.isBitstreamCapable(null))
        assertTrue(AudioOutputRules.isBitstreamCapable("ac3"))
        assertTrue(AudioOutputRules.isBitstreamCapable("audio/ac3"))
        assertTrue(AudioOutputRules.isBitstreamCapable("eac3"))
        assertTrue(AudioOutputRules.isBitstreamCapable("audio/eac3-joc"))
        assertTrue(AudioOutputRules.isBitstreamCapable("dts"))
        assertTrue(AudioOutputRules.isBitstreamCapable("truehd"))

        val aacPath = AudioOutputRules.path(
            outputMode = PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
            decodedToPcm = false,
            bitstreamCapable = false
        )
        assertEquals(AudioOutputRules.Path.DECODE, aacPath)
        assertEquals("decode engaged", AudioOutputRules.pathText(aacPath))
        assertTrue(
            "an already-decoded track needs no rebuild for a tuning change",
            !AudioOutputRules.shouldRestateAudioChain(
                decoding = true,
                tunneled = false,
                bitstreamCapable = false,
                tunnelEligible = false
            )
        )
        assertTrue(
            "a non-tunnel-eligible AAC neutral return needs no rebuild",
            !AudioOutputRules.shouldRestateAudioChain(
                decoding = false,
                tunneled = false,
                bitstreamCapable = false,
                tunnelEligible = false
            )
        )
        assertTrue(
            "restoring a tunnel-eligible Auto session does owe a rebuild",
            AudioOutputRules.shouldRestateAudioChain(
                decoding = false,
                tunneled = false,
                bitstreamCapable = true,
                tunnelEligible = true
            )
        )
    }

    @Test
    fun `MPV spdif mirror and decode decision agree for every mode`() {
        val modes = listOf(
            PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
            PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
            PlayerAudioTuning.AUDIO_OUTPUT_DECODE
        )
        modes.forEach { mode ->
            listOf(true, false).forEach { neutral ->
                listOf(true, false).forEach { night ->
                    val decode = AudioOutputRules.requiresDecode(mode, neutral, night)
                    assertEquals(
                        "requiresDecode mirror, mode=$mode neutral=$neutral night=$night",
                        decode,
                        MpvAudioChains.requiresDecode(mode, neutral, night)
                    )
                    val spdif = MpvAudioChains.audioSpdifSpec(mode, neutral, night)
                    assertEquals(
                        "empty spdif means decode, mode=$mode neutral=$neutral night=$night",
                        decode,
                        spdif.isEmpty()
                    )
                }
            }
        }
    }

    @Test
    fun `MPV INFO names audio output spdif and tuning truthfully`() {
        val passthrough = MpvInfoLines.audioSessionBlock(
            MpvInfoLines.PlaybackSession(
                audioOutputMode = PlayerAudioTuning.AUDIO_OUTPUT_AUTO,
                audioSpdifSpec = MpvAudioChains.SPDIF_CODECS,
                audioDecodeToPcm = false,
                audioBitstreamCapable = true
            )
        )
        assertTrue(passthrough.contains("Audio output: Auto · passthrough engaged"))
        assertTrue(passthrough.contains("SPDIF: ${MpvAudioChains.SPDIF_CODECS}"))
        assertTrue(passthrough.contains("Tuning: bypassed (passthrough path)"))

        val aac = MpvInfoLines.audioSessionBlock(
            MpvInfoLines.PlaybackSession(
                audioOutputMode = PlayerAudioTuning.AUDIO_OUTPUT_DECODE,
                audioSpdifSpec = "",
                audioDecodeToPcm = true,
                audioBitstreamCapable = false
            )
        )
        assertTrue(aac.contains("Audio output: Decode (PCM) · decode engaged"))
        assertTrue(aac.contains("SPDIF: off"))
        assertTrue(aac.contains("Tuning: engaged (PCM path)"))
        assertFalse(aac.contains("passthrough engaged"))
        assertFalse(aac.contains("passthrough allowed"))

        val explicit = MpvInfoLines.audioSessionBlock(
            MpvInfoLines.PlaybackSession(
                audioOutputMode = PlayerAudioTuning.AUDIO_OUTPUT_PASSTHROUGH,
                audioSpdifSpec = MpvAudioChains.SPDIF_CODECS,
                audioDecodeToPcm = false,
                audioBitstreamCapable = true
            )
        )
        assertTrue(explicit.contains("Tuning: bypassed (explicit Passthrough)"))
    }

    // ── Wiring: both panels, both engines, INFO, sync ────────────────────────

    @Test
    fun `both player panels carry the Audio Output door and bypass paint`() {
        listOf(EXO_PANEL, MPV_PANEL).forEach { path ->
            val panel = source(path)
            assertTrue("$path: Audio Output row", panel.contains("R.string.settings_audio_output"))
            assertTrue(
                "$path: options",
                panel.contains("PlayerAudioTuning.audioOutputOptions")
            )
            assertTrue(
                "$path: writes through the activity",
                panel.contains("activity.chooseAudioOutput")
            )
            assertTrue(
                "$path: downmix goes through the activity restate path",
                panel.contains("activity.chooseAudioDownmix")
            )
            assertTrue(
                "$path: volume goes through the activity restate path",
                panel.contains("activity.chooseAudioVolumeBoost")
            )
            assertTrue("$path: bypass paint", panel.contains("activity.audioTuningBypassed()"))
            assertTrue("$path: dialogue pads captured", panel.contains("pads = dialoguePads"))
        }
        val mpvPanel = source(MPV_PANEL)
        assertTrue(
            "MPV buffer row discloses deferral",
            mpvPanel.contains("R.string.player_buffer_deferral_note")
        )
    }

    @Test
    fun `Exo panel and layout disclose buffer deferral and restate from one path`() {
        val native = source(NATIVE)
        val panel = source(EXO_PANEL)
        assertTrue(
            "layout carries the note under the buffer pills",
            layout("activity_player.xml").contains("settings_buffer_note")
        )
        assertTrue(
            "Exo buffer note is set",
            native.contains("settingsBufferNote.text = getString(R.string.player_buffer_deferral_note)")
        )
        assertTrue(
            "Exo knobs use the shared activity methods",
            panel.contains("activity.chooseAudioDownmix") &&
                panel.contains("activity.chooseAudioVolumeBoost")
        )
        assertTrue(
            "one shared restate path",
            native.contains("private fun restateAudioChainForAudioChange(") &&
                native.contains("private fun restateAudioChainForNightMode()")
        )
        assertTrue(
            "Exo bypass rejection explains instead of silently applying",
            native.contains("private fun rejectIfAudioTuningBypassed(): Boolean") &&
                native.contains("settings_send_the_original_format_dolby_dts_to")
        )
        assertTrue(
            "Exo INFO uses session facts and the shared rules",
            native.contains("AudioOutputRules.path(") &&
                native.contains("AudioOutputRules.tuningLine(") &&
                !native.contains("passthrough allowed")
        )
        assertTrue(
            "Exo synced Night observes the shared pref",
            native.contains("AppPreferences.observeAudioNightMode(this@NativePlayerActivity)")
        )
    }

    @Test
    fun `MPV writes spdif at runtime restates at the playhead and reports INFO`() {
        val mpv = source(MPV)
        val view = source(MPV_VIEW)
        val info = source(MPV_INFO)
        val prefs = source(APP_PREFS)
        assertTrue(
            "runtime spdif write",
            view.contains("refreshAudioSpdif()") &&
                view.contains("MpvBackend.setPropertyString(\"audio-spdif\", spec)")
        )
        assertTrue(
            "INFO reads the session spdif",
            view.contains("fun audioSpdifSpecForInfo(): String = audioSpdifSpec()")
        )
        assertTrue(
            "MPV chooses Audio Output and restates",
            mpv.contains("internal fun chooseAudioOutput(mode: Int)") &&
                mpv.contains("private fun restateAudioChainForAudioChange()")
        )
        assertTrue(
            "MPV knobs refuse explicit Passthrough bypass",
            mpv.contains("private fun rejectIfAudioTuningBypassed(): Boolean") &&
                mpv.contains("settings_send_the_original_format_dolby_dts_to")
        )
        assertTrue(
            "MPV restates by reopening the same source at the playhead",
            mpv.contains("private fun reloadCurrentSourceForAudioRestate()") &&
                mpv.contains("MpvPlayerView.LoadRequest(")
        )
        assertTrue(
            "MPV synced Night observes the shared pref",
            mpv.contains("AppPreferences.observeAudioNightMode(this@MpvPlayerActivity)")
        )
        assertTrue(
            "MPV INFO appends the session audio lines",
            mpv.contains("MpvInfoLines.audioSessionBlock(session)") &&
                info.contains("fun audioSessionBlock(session: PlaybackSession): String")
        )
        assertTrue("INFO names SPDIF", info.contains("\"SPDIF: \$spdif\\n\""))
        assertTrue(
            "prefs expose the synced Night observer",
            prefs.contains("fun observeAudioNightMode(context: Context): Flow<Boolean>")
        )
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun layout(name: String): String {
        val main = sourceRoot().parentFile
        val file = File(File(main, "res/layout"), name)
        assertTrue("layout missing: $file", file.isFile)
        return file.readText()
    }

    private fun sourceRoot(): File {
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

    private companion object {
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
        const val MPV_INFO = "com/kennyb1201/kbstream/ui/player/MpvInfoLines.kt"
        const val EXO_PANEL = "com/kennyb1201/kbstream/ui/player/PlayerPanelSection.kt"
        const val MPV_PANEL = "com/kennyb1201/kbstream/ui/player/MpvSettingsSection.kt"
        const val APP_PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
    }
}
