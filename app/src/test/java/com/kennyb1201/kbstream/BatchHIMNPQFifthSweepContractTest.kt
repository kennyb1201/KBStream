package com.kennyb1201.kbstream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batches H, I, M, N, P, Q of the fifth sweep: wiring contracts. */
class BatchHIMNPQFifthSweepContractTest {

    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `batch H removes unused deps, gates startup residuals and derives HTTP clients`() {
        val gradle = read("app/build.gradle.kts")
        assertFalse(gradle.contains("libs.androidx.tv.foundation"))
        assertFalse(gradle.contains("libs.coil.gif"))
        val main = read("app/src/main/java/com/kennyb1201/kbstream/MainActivity.kt")
        assertFalse(main.contains("PO_TOKEN_WARM_DELAY_MS"))
        val kids = read("app/src/main/java/com/kennyb1201/kbstream/data/sync/KidsTimeGuard.kt")
        assertTrue(kids.contains("ProfileManager.activeProfile.value"))
        assertTrue(kids.contains("active?.kidsMaxAge != null"))
        val profile = read("app/src/main/java/com/kennyb1201/kbstream/data/sync/ProfileManager.kt")
        assertTrue(profile.contains("fun finalizeAvatarSuspend("))
        assertTrue(profile.contains("Dispatchers.IO"))
        listOf(
            "data/sports/EspnSportsRepository.kt",
            "data/sports/TheSportsDbClient.kt",
            "data/imdb/ImdbTrailerResolver.kt",
            "data/imdb/ImdbTrailerApi.kt",
            "data/sync/TvPairingClient.kt"
        ).forEach { path ->
            assertTrue("$path derives from BaseHttpClient", read("app/src/main/java/com/kennyb1201/kbstream/$path").contains("BaseHttpClient.derived"))
        }
        val generator = read("baselineprofile/src/main/java/com/kennyb1201/kbstream/baselineprofile/BaselineProfileGenerator.kt")
        assertTrue(generator.contains("phoneTouchJourney"))
        assertTrue(generator.contains("guideEntryJourney"))
        assertTrue(generator.contains("playerStartJourney"))
    }

    @Test
    fun `batch I wires predictive back, player insets and config changes`() {
        val predictive = read("app/src/main/java/com/kennyb1201/kbstream/ui/mobile/PredictiveBack.kt")
        assertTrue(predictive.contains("PredictiveBackHandler"))
        val main = read("app/src/main/java/com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("PhonePredictiveBack(enabled = interceptBack)"))
        assertTrue(main.contains("if (com.kennyb1201.kbstream.FormFactor.isTv)"))
        val edge = read("app/src/main/java/com/kennyb1201/kbstream/ui/player/PlayerEdgeToEdge.kt")
        assertTrue(edge.contains("setDecorFitsSystemWindows"))
        assertTrue(edge.contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES"))
        listOf("MpvPlayerActivity.kt", "ExternalPlayerActivity.kt").forEach { file ->
            assertTrue(read("app/src/main/java/com/kennyb1201/kbstream/ui/player/$file").contains("PlayerEdgeToEdge.apply(this)"))
        }
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("fontScale|locale"))
        assertTrue(manifest.contains("android:supportsRtl=\"true\""))
    }

    @Test
    fun `batch M wires system captions, descriptive audio and reduced font growth`() {
        val prefs = read("app/src/main/java/com/kennyb1201/kbstream/data/settings/AppPreferences.kt")
        val captionReader = read("app/src/main/java/com/kennyb1201/kbstream/ui/player/SystemCaptionReader.kt")
        assertTrue(captionReader.contains("CaptioningManager"))
        assertTrue(prefs.contains("getPreferDescriptiveAudio"))
        assertTrue(prefs.contains("KEY_PREFER_DESCRIPTIVE_AUDIO"))
        val sync = read("app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        assertTrue(sync.contains("prefer_descriptive_audio"))
        val nativePlayer = read("app/src/main/java/com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")
        assertTrue(nativePlayer.contains("SystemCaptionRules"))
        assertTrue(nativePlayer.contains("preferredAudioIndex"))
        assertTrue(nativePlayer.contains("isDescriptiveLabel"))
    }

    @Test
    fun `batch N deleted unused Expanded rules because MobileWindowSize owns width classes`() {
        assertFalse(
            "ExpandedSurfaceRules must have no third state",
            File("src/main/java/com/kennyb1201/kbstream/ui/mobile/ExpandedSurfaceRules.kt").exists() ||
                File("app/src/main/java/com/kennyb1201/kbstream/ui/mobile/ExpandedSurfaceRules.kt").exists()
        )
        val window = read("app/src/main/java/com/kennyb1201/kbstream/ui/mobile/MobileWindowSize.kt")
        assertTrue(window.contains("calculateWindowSizeClass"))
        assertTrue(window.contains("enum class MobileWidthClass"))
        listOf(
            "homeContentMaxWidthDp",
            "searchContentMaxWidthDp",
            "detailTwoPaneApplies",
            "settingsTwoPaneApplies",
            "navigationRailApplies"
        ).forEach { rule -> assertTrue("missing width-class rule $rule", window.contains(rule)) }
    }

    @Test
    fun `batch P declares the media library service and active-profile rows`() {
        val service = read("app/src/main/java/com/kennyb1201/kbstream/ui/player/PlaybackLibraryService.kt")
        assertTrue(service.contains("MediaLibraryService"))
        assertTrue(service.contains("onGetLibraryRoot"))
        assertTrue(service.contains("CwWidgetStore.read(applicationContext)"))
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
        assertTrue(manifest.contains(".ui.player.PlaybackLibraryService"))
        assertTrue(manifest.contains("foregroundServiceType=\"mediaPlayback\""))
    }

    @Test
    fun `batch Q wires shortcuts, share target, widget configure, voice and wear`() {
        val shortcuts = read("app/src/main/java/com/kennyb1201/kbstream/widget/ShortcutPublisher.kt")
        assertTrue(shortcuts.contains("ShortcutManagerCompat.setDynamicShortcuts"))
        assertTrue(shortcuts.contains("snapshotProfile != activeProfile"))
        val share = read("app/src/main/java/com/kennyb1201/kbstream/ui/search/ShareTargetRules.kt")
        assertTrue(share.contains("extractQuery"))
        val main = read("app/src/main/java/com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(main.contains("Intent.ACTION_SEND"))
        assertTrue(main.contains("ShareTargetRules.extractQuery"))
        val config = read("app/src/main/java/com/kennyb1201/kbstream/widget/CwWidgetConfig.kt")
        assertTrue(config.contains("CwWidgetConfigureActivity"))
        assertTrue(config.contains("fun profileFor(context: Context, appWidgetId: Int)"))
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("APPWIDGET_CONFIGURE"))
        assertTrue(manifest.contains("android.intent.action.SEND"))
        val voice = read("app/src/main/java/com/kennyb1201/kbstream/ui/components/VoiceSearch.kt")
        assertTrue(voice.contains("EXTRA_LANGUAGE"))
        assertTrue(voice.contains("PARTIAL_RESULTS"))
        assertTrue(
            "dead wear provider must not ship",
            !manifest.contains("BIND_TILE_PROVIDER") && !manifest.contains("WearTileService")
        )
    }
}
