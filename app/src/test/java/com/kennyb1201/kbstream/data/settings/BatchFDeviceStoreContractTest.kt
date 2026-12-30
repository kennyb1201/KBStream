package com.kennyb1201.kbstream.data.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kennyb1201.kbstream.data.backup.BackupDocument
import com.kennyb1201.kbstream.data.player.AspectRatioRules
import com.kennyb1201.kbstream.data.player.PlaybackDecisionDiagnostics
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.settings.prefs.Prefs
import com.kennyb1201.kbstream.data.sync.PrefsPayloadBuilder
import com.kennyb1201.kbstream.data.sync.ProfileStorage
import com.kennyb1201.kbstream.domain.streamengine.AutoPlayQuality
import com.kennyb1201.kbstream.domain.streamengine.RenditionCapRules
import com.kennyb1201.kbstream.ui.player.PlaybackSpeedRules
import com.kennyb1201.kbstream.ui.player.pipAspectRatio
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = BatchFDeviceStoreContractTest.NoopApplication::class)
class BatchFDeviceStoreContractTest {

    class NoopApplication : Application()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val profileStore
        get() = Prefs.file(context, ProfileStorage.prefsName(context, "kbstream_player_prefs"))

    private val deviceStore
        get() = Prefs.file(context, "kbstream_device_prefs")

    @Before
    fun clearStores() {
        profileStore.edit().clear().commit()
        deviceStore.edit().clear().commit()
        PlaybackDecisionDiagnostics.reset()
        PlayerEngine.clearManualEngineSwitch()
    }

    @Test
    fun `device store is one answer per box and setters write only the device store`() {
        AppPreferences.setStripHdr10Plus(context, true)
        AppPreferences.setMatchFrameRate(context, true)
        AppPreferences.setAudioOutput(context, 1)
        AppPreferences.setDefaultAspectRatio(context, AspectRatioRules.MODE_ZOOM)

        // A profile's old per-profile value cannot override the device answer.
        profileStore.edit()
            .putBoolean("strip_hdr10_plus", false)
            .putBoolean("match_frame_rate", false)
            .putInt("audio_output_mode", 2)
            .putInt("default_aspect_ratio", 0)
            .commit()

        assertTrue(AppPreferences.getStripHdr10Plus(context))
        assertTrue(AppPreferences.getMatchFrameRate(context))
        assertEquals(1, AppPreferences.getAudioOutput(context))
        assertEquals(AspectRatioRules.MODE_ZOOM, AppPreferences.getDefaultAspectRatio(context))

        // Setters never write profile prefs.
        assertFalse(profileStore.contains("dv_compat_mode"))
        assertFalse(profileStore.contains("mpv_vo"))
        assertEquals(true, deviceStore.getBoolean("strip_hdr10_plus", false))
        assertEquals(true, deviceStore.getBoolean("match_frame_rate", false))
        assertEquals(1, deviceStore.getInt("audio_output_mode", -1))
        assertEquals(AspectRatioRules.MODE_ZOOM, deviceStore.getInt("default_aspect_ratio", -1))
    }

    @Test
    fun `legacy profile values seed the device store once and then stop reaching in`() {
        profileStore.edit()
            .putInt("dv_compat_mode", AppPreferences.DV_COMPAT_ALL)
            .putBoolean("strip_hdr10_plus", true)
            .putInt("audio_downmix_target", 2)
            .putInt("audio_dialogue_boost", 3)
            .putInt("audio_volume_boost_db", 6)
            .putInt("max_auto_play_quality", AutoPlayQuality.CAP_720)
            .putInt("audio_decoder", AppPreferences.AUDIO_DECODER_PREFER_APP)
            .putString("mpv_vo", AppPreferences.MPV_VO_GPU_NEXT)
            .putBoolean("mpv_hwdec_enabled", false)
            .putBoolean("prefer_whole_frame_rate", true)
            .putBoolean("enable_tunneling", true)
            .putBoolean("enable_pip", true)
            .commit()

        assertEquals(AppPreferences.DV_COMPAT_ALL, AppPreferences.getDvCompatMode(context))
        assertTrue(AppPreferences.getStripHdr10Plus(context))
        assertEquals(2, AppPreferences.getAudioDownmix(context))
        assertEquals(3, AppPreferences.getAudioDialogueBoost(context))
        assertEquals(6, AppPreferences.getAudioVolumeBoostDb(context))
        assertEquals(AutoPlayQuality.CAP_720, AppPreferences.getMaxAutoPlayQuality(context))
        assertEquals(AppPreferences.AUDIO_DECODER_PREFER_APP, AppPreferences.getAudioDecoder(context))
        assertEquals(AppPreferences.MPV_VO_GPU_NEXT, AppPreferences.getMpvVoMode(context))
        assertFalse(AppPreferences.getMpvHardwareDecoding(context))
        assertTrue(AppPreferences.getPreferWholeFrameRate(context))
        assertTrue(AppPreferences.getEnableTunneling(context))
        assertTrue(AppPreferences.getEnablePip(context))
        assertEquals(AutoPlayQuality.CAP_720, deviceStore.getInt("max_auto_play_quality", -1))

        // Rewriting the profile's old key must not change the device answer.
        profileStore.edit()
            .putInt("audio_downmix_target", 6)
            .putBoolean("strip_hdr10_plus", false)
            .commit()
        assertEquals(2, AppPreferences.getAudioDownmix(context))
        assertTrue(AppPreferences.getStripHdr10Plus(context))
    }

    @Test
    fun `fresh install reads defaults without seeding either store`() {
        assertEquals(AppPreferences.DV_COMPAT_AUTO, AppPreferences.getDvCompatMode(context))
        assertFalse(AppPreferences.getStripHdr10Plus(context))
        assertEquals(0, AppPreferences.getAudioOutput(context))
        assertEquals(0, AppPreferences.getDefaultAspectRatio(context))
        assertEquals(AutoPlayQuality.CAP_AUTO, AppPreferences.getMaxAutoPlayQuality(context))
        assertEquals(AspectRatioRules.MODE_FIT, AppPreferences.getDefaultAspectRatio(context))
        assertTrue(deviceStore.all.isEmpty())
        assertTrue(profileStore.all.isEmpty())
    }

    @Test
    fun `device store keys are excluded from sync and named in backup scope`() {
        val family = AppPreferences.DEVICE_PREF_KEYS + listOf(
            "dv_convert_p7_to_81",
            "dv_convert_p5_to_81",
            "dv_passthrough_failed_at",
            "prefer_whole_frame_rate",
            "cellular_data_saver"
        )
        family.forEach { key ->
            assertTrue("$key must be excluded from sync", key in PrefsPayloadBuilder.EXCLUDED_PREF_KEYS)
            assertFalse("$key must not sync", key in PrefsPayloadBuilder.SYNCED_PREF_KEYS)
        }
        val backup = source("data/backup/BackupDocument.kt")
        assertTrue(backup.contains("DEVICE_PREFS_SCOPE_NOTE"))
        assertTrue(source("data/backup/BackupManager.kt").contains("BackupDocument.DEVICE_PREFS_SCOPE_NOTE"))
        assertTrue(BackupDocument.DEVICE_PREFS_SCOPE_NOTE.contains("stay on"))
        assertTrue(BackupDocument.DEVICE_PREFS_SCOPE_NOTE.contains("not carried"))
    }

    @Test
    fun `adaptive rendition cap admits only tracks at or below the ceiling`() {
        val cap720 = RenditionCapRules.limits(AutoPlayQuality.CAP_720)
        assertEquals(1280, cap720.maxWidth)
        assertEquals(720, cap720.maxHeight)
        assertTrue(RenditionCapRules.admits(1280, 720, 3_000_000, AutoPlayQuality.CAP_720))
        assertFalse(RenditionCapRules.admits(1920, 1080, 5_000_000, AutoPlayQuality.CAP_720))
        assertFalse(RenditionCapRules.admits(1280, 720, 8_000_000, AutoPlayQuality.CAP_720))
        assertTrue(RenditionCapRules.admits(1920, 1080, 7_000_000, AutoPlayQuality.CAP_1080))
        assertFalse(RenditionCapRules.admits(3840, 2160, 12_000_000, AutoPlayQuality.CAP_1080))
        assertTrue(RenditionCapRules.admits(3840, 2160, 15_000_000, AutoPlayQuality.CAP_2160))
        assertTrue(
            "CAP_AUTO must leave adaptive playback unbounded",
            RenditionCapRules.admits(7680, 4320, 120_000_000, AutoPlayQuality.CAP_AUTO)
        )
        val native = source("ui/player/NativePlayerActivity.kt")
        assertTrue(native.contains(".setMaxVideoSize(limits.maxWidth, limits.maxHeight)"))
        assertTrue(native.contains(".setMaxVideoBitrate(limits.maxBitrate)"))
        assertTrue(native.contains("fun applyRenditionCap()"))
        assertTrue(source("ui/settings/SettingsScreen.kt").contains("settings_rendition_cap_note"))
        assertTrue(source("ui/mobile/SettingsScreenMobile.kt").contains("settings_rendition_cap_note"))
    }

    @Test
    fun `speed doors share one shape and live speed labels its edge effect`() {
        assertEquals("1x", PlaybackSpeedRules.speedText(1f))
        assertEquals("1.5x", PlaybackSpeedRules.speedText(1.5f))
        val native = source("ui/player/NativePlayerActivity.kt")
        val mpv = source("ui/player/MpvPlayerActivity.kt")
        val nativePanel = source("ui/player/PlayerPanelSection.kt")
        val mpvPanel = source("ui/player/MpvSettingsSection.kt")
        assertTrue(native.contains("internal val SPEED_OPTIONS = PlaybackSpeedRules.OPTIONS"))
        assertTrue(nativePanel.contains("PlaybackSpeedRules.OPTIONS.map"))
        assertTrue(mpvPanel.contains("SPEED_OPTIONS.map"))
        assertTrue(native.contains("PlaybackSpeedRules.optionLabel(this, speed, isLiveChannel)"))
        assertTrue(mpv.contains("PlaybackSpeedRules.optionLabel(this, speed, isLiveContent)"))
        assertTrue(nativePanel.contains("PlaybackSpeedRules.liveNote(context)"))
        assertTrue(mpvPanel.contains("PlaybackSpeedRules.liveNote(activity)"))
    }

    @Test
    fun `pip honors aspect and survives the round trip`() {
        assertEquals(16, pipAspectRatio(1080, 1920, AspectRatioRules.MODE_FORCE_16_9).numerator)
        assertEquals(9, pipAspectRatio(1080, 1920, AspectRatioRules.MODE_FORCE_16_9).denominator)
        assertEquals(4, pipAspectRatio(1920, 1080, AspectRatioRules.MODE_FORCE_4_3).numerator)
        assertEquals(3, pipAspectRatio(1920, 1080, AspectRatioRules.MODE_FORCE_4_3).denominator)
        assertEquals(
            16,
            pipAspectRatio(0, 0, AspectRatioRules.MODE_FOLLOW_GLOBAL, AspectRatioRules.MODE_FORCE_16_9)
                .numerator
        )
        val native = source("ui/player/NativePlayerActivity.kt")
        val mpv = source("ui/player/MpvPlayerActivity.kt")
        assertTrue(native.contains("aspectIndex = resizeModeIndex"))
        assertTrue(native.contains("defaultAspectIndex = AppPreferences.getDefaultAspectRatio(this)"))
        assertTrue(mpv.contains("aspectIndex = resizeModeIndex"))
        assertTrue(mpv.contains("defaultAspectIndex = AppPreferences.getDefaultAspectRatio(this)"))
        assertTrue(native.substringAfter("override fun onPictureInPictureModeChanged").contains("applyAspectMode(resizeModeIndex)"))
        assertTrue(mpv.substringAfter("override fun onPictureInPictureModeChanged").contains("surface?.setAspectMode(resizeModeIndex)"))
    }

    @Test
    fun `diagnostics counts only routing reason aspect mode and dv track kind`() {
        PlayerEngine.launchPrefersMpv(
            chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
            mpvAvailable = false,
            mpvForAnime = false,
            isAnime = false
        )
        PlayerEngine.launchPrefersMpv(
            chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
            mpvAvailable = true,
            mpvForAnime = true,
            isAnime = true
        )
        PlaybackDecisionDiagnostics.recordAspect(AspectRatioRules.MODE_ZOOM)
        PlaybackDecisionDiagnostics.recordDvSuppression("video")
        val summary = PlaybackDecisionDiagnostics.summary()
        assertNotNull(summary)
        assertTrue(summary!!.contains("libmpv-unavailable=1"))
        assertTrue(summary.contains("toggle=1"))
        assertTrue(summary.contains("aspect[1=1]"))
        assertTrue(summary.contains("dvSuppress[video=1]"))
        assertFalse(summary.contains("http"))
        val diagnostics = source("data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("PlaybackDecisionDiagnostics.summary()"))
        val native = source("ui/player/NativePlayerActivity.kt")
        assertTrue(native.contains("recordAspect(aspectIndex)"))
        assertTrue(native.contains("recordDvSuppression(failingTrackKind.name)"))
        assertTrue(source("ui/player/MpvPlayerActivity.kt").contains("recordAspect(resizeModeIndex)"))
    }

    @Test
    fun `talkback semantics and search anchors cover the new rows on both surfaces`() {
        assertTrue(source("ui/player/PillPanelUi.kt").contains("contentDescription = text"))
        val search = source("ui/settings/SettingsSearch.kt")
        assertTrue(search.contains("\"playback.max-auto-play-quality\""))
        assertTrue(search.contains("rendition adaptive hls dash"))
        assertTrue(source("ui/settings/SettingsScreen.kt").contains("SettingsSearchIndex.entryFor(\"playback.max-auto-play-quality\")"))
        assertTrue(source("ui/mobile/SettingsScreenMobile.kt").contains("searchKey = \"playback.max-auto-play-quality\""))
        val nativePanel = source("ui/player/PlayerPanelSection.kt")
        val mpvPanel = source("ui/player/MpvSettingsSection.kt")
        assertTrue(nativePanel.contains("audioOutputPills.forEach"))
        assertTrue(mpvPanel.contains("audioOutputPills.forEach"))
        assertTrue(nativePanel.contains("view.contentDescription"))
        assertTrue(mpvPanel.contains("view.contentDescription"))
    }

    @Test
    fun `field protocol and french locale are present`() {
        val doc = File(repoRoot(), "docs/batch_f_field_protocol.md")
        assertTrue(doc.isFile)
        val text = doc.readText()
        listOf(
            "Portrait phone aspect",
            "Anime routing",
            "Download airplane mode",
            "Kids in-player gate",
            "Profile switch keeps device answers",
            "Downmix in Auto",
            "One paste after use"
        ).forEach { assertTrue("protocol missing: $it", text.contains(it)) }
        assertEquals(AppLanguage.UiCoverage.FULL, AppLanguage.uiCoverage("fr"))
        assertTrue(File(resRoot(), "values-fr/strings.xml").isFile)
    }

    private fun source(path: String): String =
        File(repoRoot(), "app/src/main/java/com/kennyb1201/kbstream/$path").readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java/com/kennyb1201/kbstream").isDirectory) return dir
            dir = dir.parentFile
        }
        error("repo root not found")
    }

    private fun resRoot(): File = File(repoRoot(), "app/src/main/res")
}
