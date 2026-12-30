package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Appearance Batch C: Night Mode is provable audio-only compression.
 *
 * Pins the Standard curve byte-for-byte, the Gentle/Strong ordering, the proof
 * line's honest path tokens, independent default-off visual night, Exo/MPV live
 * toggle wiring, and the synced preference keys.
 */
class AppearanceNightModeBatchCContractTest {

    @Test
    fun `Standard is the shipped curve on both engines`() {
        assertEquals(
            "dynaudnorm=framelen=150:maxgain=2:peak=0.95",
            MpvAudioChains.nightModeFilter(NightStrength.STANDARD)
        )
        assertEquals(
            MpvAudioChains.NIGHT_MODE_FILTER,
            MpvAudioChains.nightModeFilter(NightStrength.STANDARD)
        )
        assertTrue(MpvAudioChains.nightModeFilter(NightStrength.GENTLE).contains("maxgain=1.4"))
        assertTrue(MpvAudioChains.nightModeFilter(NightStrength.STRONG).contains("maxgain=3"))
        assertEquals(-18f, AudioDownmix.NightModeCompressor.THRESHOLD_DB, 0f)
        assertEquals(3f, AudioDownmix.NightModeCompressor.RATIO, 0f)
        assertEquals(6f, AudioDownmix.NightModeCompressor.MAKEUP_DB, 0f)
        assertEquals(0.97f, AudioDownmix.NightModeCompressor.PEAK_CEILING, 0f)
    }

    @Test
    fun `Gentle compresses less and Strong more than Standard`() {
        fun loudGain(strength: NightStrength): Float {
            val c = AudioDownmix.NightModeCompressor(strength = strength)
            repeat(3_000) { c.nextGain(meanSquare = 0.5f, peak = 0.9f) }
            return c.currentGain
        }
        val gentle = loudGain(NightStrength.GENTLE)
        val standard = loudGain(NightStrength.STANDARD)
        val strong = loudGain(NightStrength.STRONG)
        assertTrue("gentle=$gentle standard=$standard", gentle > standard)
        assertTrue("standard=$standard strong=$strong", standard > strong)

        fun quietGain(strength: NightStrength): Float {
            val c = AudioDownmix.NightModeCompressor(strength = strength)
            repeat(30_000) { c.nextGain(meanSquare = 0.0001f, peak = 0.02f) }
            return c.currentGain
        }
        val quietGentle = quietGain(NightStrength.GENTLE)
        val quietStandard = quietGain(NightStrength.STANDARD)
        val quietStrong = quietGain(NightStrength.STRONG)
        assertTrue("quiet lift grows with strength", quietGentle < quietStandard)
        assertTrue("quiet lift grows with strength", quietStandard < quietStrong)
    }

    @Test
    fun `proof line names state strength and the real path, never bare ON`() {
        val exo = NightModeRules.audioProofLine(
            engine = NightModeRules.Engine.EXO,
            enabled = true,
            strength = NightStrength.STANDARD
        )
        assertTrue(exo.contains("Night: on"))
        assertTrue(exo.contains("Strength Standard"))
        assertTrue(exo.contains("Exo compressor engaged"))
        assertTrue(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.MPV,
                enabled = true,
                strength = NightStrength.STRONG
            ).contains("MPV dynaudnorm engaged")
        )
        listOf(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.EXO,
                enabled = true,
                strength = NightStrength.STANDARD,
                passthrough = true,
                bypassReason = "explicit Passthrough"
            ),
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.MPV,
                enabled = true,
                strength = NightStrength.STANDARD,
                passthrough = true
            )
        ).forEach { line ->
            assertTrue("bypass must be named: $line", line.contains("bypassed-passthrough"))
            assertFalse("bypass must not claim engaged: $line", line.contains("engaged"))
        }
        listOf(
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.EXTERNAL,
                enabled = true,
                strength = NightStrength.STANDARD
            ),
            NightModeRules.audioProofLine(
                engine = NightModeRules.Engine.EXO,
                enabled = true,
                strength = NightStrength.STANDARD,
                cast = true
            )
        ).forEach { line ->
            assertTrue("external/cast bypass: $line", line.contains("bypassed-external"))
        }
        val off = NightModeRules.audioProofLine(
            engine = NightModeRules.Engine.MPV,
            enabled = false,
            strength = NightStrength.STANDARD
        )
        assertTrue(off.contains("Night: off"))
        assertFalse(off.contains("engaged"))
    }

    @Test
    fun `visual night is independent, default off, scheduled and bypassed outside players`() {
        assertFalse(
            NightModeRules.visualNightActive(
                enabled = false,
                nowMinutes = 23 * 60,
                startMinutes = 22 * 60,
                endMinutes = 6 * 60
            )
        )
        assertTrue(
            NightModeRules.visualNightActive(
                enabled = true,
                nowMinutes = 23 * 60,
                startMinutes = 22 * 60,
                endMinutes = 6 * 60
            )
        )
        assertFalse(
            NightModeRules.visualNightActive(
                enabled = true,
                nowMinutes = 12 * 60,
                startMinutes = 22 * 60,
                endMinutes = 6 * 60
            )
        )
        assertFalse(
            NightModeRules.visualNightActive(
                enabled = true,
                nowMinutes = 23 * 60,
                startMinutes = 22 * 60,
                endMinutes = 6 * 60,
                external = true
            )
        )
        assertFalse(
            NightModeRules.visualNightActive(
                enabled = true,
                nowMinutes = 23 * 60,
                startMinutes = 22 * 60,
                endMinutes = 6 * 60,
                cast = true
            )
        )
        assertEquals(0, NightModeRules.visualNightOverlayColor(false, 30, 35))
        assertNotEquals(0, NightModeRules.visualNightOverlayColor(true, 30, 35))
        assertTrue(NightModeRules.inVisualNightSchedule(23 * 60, 22 * 60, 6 * 60))
    }

    @Test
    fun `live toggles write the state and proof plumbing is wired`() {
        val view = source("ui/player/MpvPlayerView.kt")
        val setNight = view.substringAfter("fun setNightMode(enabled: Boolean)").substringBefore("fun setNightStrength")
        assertTrue("MPV live toggle re-issues spdif", setNight.contains("refreshAudioSpdif()"))
        assertTrue("MPV live toggle re-issues af", setNight.contains("applyAudioFilters()"))
        assertTrue(view.contains("fun setNightStrength(strength: NightStrength)"))

        val native = source("ui/player/NativePlayerActivity.kt")
        assertTrue(native.contains("private fun restateAudioChainForNightMode(): Boolean"))
        assertTrue(native.contains("val deferred = restateAudioChainForNightMode()"))
        assertTrue(
            "Exo ON toast only when not deferred",
            native.contains("if (!deferred) showNightModeToast(enabled = true, passthroughReturning = false)")
        )
        assertTrue(native.contains("NightModeTrace.note(nightProof)"))
        assertTrue(native.contains("observeSyncedVisualNight()"))

        val mpv = source("ui/player/MpvPlayerActivity.kt")
        assertTrue(mpv.contains("internal fun chooseNightMode(enabled: Boolean)"))
        assertTrue(mpv.contains("surface?.setNightMode(enabled)"))
        assertTrue(mpv.contains("NightModeTrace.note("))
        assertTrue(mpv.contains("observeSyncedVisualNight()"))

        val info = source("ui/player/MpvInfoLines.kt")
        assertTrue(info.contains("NightModeRules.audioProofLine("))
        assertTrue(source("ui/player/AudioDownmixProcessor.kt").contains("nightCompressor.applyStrength(nightStrength)"))
        assertTrue(source("data/reporting/Diagnostics.kt").contains("NightModeTrace.line()"))
        val external = source("ui/player/ExternalPlayerActivity.kt")
        assertTrue(external.contains("NightModeTrace.note(") && external.contains("Engine.EXTERNAL"))
    }

    @Test
    fun `new settings are synced and the copy describes audio only`() {
        val prefs = source("data/settings/AppPreferences.kt")
        assertTrue(prefs.contains("getBoolean(KEY_VISUAL_NIGHT_ENABLED, false)"))
        assertTrue(prefs.contains("fun setAudioNightStrength(context: Context, strength: String)"))
        assertTrue(prefs.contains("syncDisplayPrefsBlob(context)"))
        val keys = listOf(
            "audio_night_strength",
            "visual_night_enabled",
            "visual_night_dim",
            "visual_night_warmth",
            "visual_night_schedule_start",
            "visual_night_schedule_end"
        )
        val sync = source("data/sync/SyncPrefsPayload.kt")
        val backup = source("data/backup/BackupDocument.kt")
        keys.forEach { key ->
            assertTrue("sync key $key", sync.contains("\"$key\""))
            assertTrue("backup key $key", backup.contains("\"$key\""))
        }
        val strings = File(mainRoot().parentFile, "res/values/strings.xml").readText()
        assertTrue(strings.contains("Audio only: lifts quiet parts"))
        assertTrue(strings.contains("the picture is unchanged"))
    }

    private fun source(relative: String): String {
        val file = File(mainRoot(), "com/kennyb1201/kbstream/$relative")
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun mainRoot(): File {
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
