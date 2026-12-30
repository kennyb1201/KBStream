package com.kennyb1201.kbstream.ui.player

import com.kennyb1201.kbstream.data.player.AspectRatioRules
import com.kennyb1201.kbstream.data.player.HostFailureMemory
import com.kennyb1201.kbstream.data.player.PlayerEngine
import com.kennyb1201.kbstream.data.settings.AppPreferences
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A (playback engine / display): aspect + routing correctness.
 *
 * The pure rules are exercised directly; the Android wiring is pinned from
 * source, the same way the player contracts in this tree are tested.
 */
class BatchAPlaybackContractTest {

    @After
    fun tearDown() {
        PlayerEngine.clearManualEngineSwitch()
        HostFailureMemory.clear()
    }

    // ── Aspect mode math (both engines) ─────────────────────────────────────

    @Test
    fun `exo aspect index maps to a resize base instead of media3 constants`() {
        assertEquals(
            AspectRatioRules.ResizeBase.FIT,
            AspectRatioRules.resizeBase(AspectRatioRules.MODE_FIT)
        )
        assertEquals(
            AspectRatioRules.ResizeBase.ZOOM,
            AspectRatioRules.resizeBase(AspectRatioRules.MODE_ZOOM)
        )
        assertEquals(
            AspectRatioRules.ResizeBase.FILL,
            AspectRatioRules.resizeBase(AspectRatioRules.MODE_FILL)
        )
        assertEquals(
            AspectRatioRules.ResizeBase.FORCED,
            AspectRatioRules.resizeBase(AspectRatioRules.MODE_FORCE_16_9)
        )
        assertEquals(
            AspectRatioRules.ResizeBase.FORCED,
            AspectRatioRules.resizeBase(AspectRatioRules.MODE_FORCE_4_3)
        )
        assertNull(AspectRatioRules.forcedAspect(AspectRatioRules.MODE_ZOOM))
        assertNull(AspectRatioRules.forcedAspect(AspectRatioRules.MODE_FILL))
    }

    @Test
    fun `fit letterboxes or pillarboxes, fill stretches, zoom covers`() {
        val portrait = 1080f / 1920f
        val tv = 1920f / 1080f
        val wide = 16f / 9f
        val classic = 4f / 3f

        val fitWidePortrait = AspectRatioRules.quadScale(
            wide,
            portrait,
            AspectRatioRules.MODE_FIT
        )
        assertScale(1f, 0.31640625f, fitWidePortrait)

        val fitClassicTv = AspectRatioRules.quadScale(
            classic,
            tv,
            AspectRatioRules.MODE_FIT
        )
        assertScale(0.75f, 1f, fitClassicTv)

        assertScale(
            1f,
            1f,
            AspectRatioRules.quadScale(wide, portrait, AspectRatioRules.MODE_FILL)
        )
        assertScale(
            1f,
            1f,
            AspectRatioRules.quadScale(classic, tv, AspectRatioRules.MODE_FILL)
        )

        // Cover crops; it never letterboxes.
        val zoomPortrait = AspectRatioRules.quadScale(
            wide,
            portrait,
            AspectRatioRules.MODE_ZOOM
        )
        assertScale(3.1604939f, 1f, zoomPortrait)
        assertTrue("Zoom on a portrait phone must actually zoom", zoomPortrait.scaleX > 1f)
        val zoomClassicTv = AspectRatioRules.quadScale(
            classic,
            tv,
            AspectRatioRules.MODE_ZOOM
        )
        assertScale(1f, 1.3333334f, zoomClassicTv)
    }

    @Test
    fun `forced ratios pin a misflagged stream to the chosen frame`() {
        val tv = 1920f / 1080f
        val portrait = 1080f / 1920f
        val misflagged = 1.25f // e.g. 720x576 flagged as 5:4

        // The forced frame ignores the coded aspect entirely.
        val forced169OnTv = AspectRatioRules.quadScale(
            misflagged,
            tv,
            AspectRatioRules.MODE_FORCE_16_9
        )
        assertScale(1f, 1f, forced169OnTv)
        assertEquals(
            "forced 16:9 is independent of the coded ratio",
            forced169OnTv,
            AspectRatioRules.quadScale(
                AspectRatioRules.ASPECT_16_9,
                tv,
                AspectRatioRules.MODE_FORCE_16_9
            )
        )
        assertScale(
            1f,
            0.31640625f,
            AspectRatioRules.quadScale(
                4f / 3f,
                portrait,
                AspectRatioRules.MODE_FORCE_16_9
            )
        )

        assertScale(
            0.75f,
            1f,
            AspectRatioRules.quadScale(
                misflagged,
                tv,
                AspectRatioRules.MODE_FORCE_4_3
            )
        )
        assertEquals(AspectRatioRules.ASPECT_16_9, AspectRatioRules.forcedAspect(3)!!, 0.0001f)
        assertEquals(AspectRatioRules.ASPECT_4_3, AspectRatioRules.forcedAspect(4)!!, 0.0001f)
    }

    @Test
    fun `mpv settings follow the same per-mode mapping as exo`() {
        val fit = AspectRatioRules.mpvSettings(AspectRatioRules.MODE_FIT)
        assertTrue(fit.keepAspect)
        assertEquals(0.0, fit.panscan, 0.0001)
        assertEquals("no", fit.videoAspectOverride)

        val zoom = AspectRatioRules.mpvSettings(AspectRatioRules.MODE_ZOOM)
        assertTrue(zoom.keepAspect)
        assertEquals(1.0, zoom.panscan, 0.0001)
        assertEquals("no", zoom.videoAspectOverride)

        val fill = AspectRatioRules.mpvSettings(AspectRatioRules.MODE_FILL)
        assertFalse(fill.keepAspect)
        assertEquals(0.0, fill.panscan, 0.0001)
        assertEquals("no", fill.videoAspectOverride)

        val forced169 = AspectRatioRules.mpvSettings(AspectRatioRules.MODE_FORCE_16_9)
        assertTrue(forced169.keepAspect)
        assertEquals(0.0, forced169.panscan, 0.0001)
        assertEquals("16:9", forced169.videoAspectOverride)

        val forced43 = AspectRatioRules.mpvSettings(AspectRatioRules.MODE_FORCE_4_3)
        assertTrue(forced43.keepAspect)
        assertEquals("4:3", forced43.videoAspectOverride)

        // Clamping applies to MPV too, and every mode has one base.
        assertEquals(forced43, AspectRatioRules.mpvSettings(99))
        assertEquals("no", AspectRatioRules.mpvSettings(-3).videoAspectOverride)
    }

    @Test
    fun `anamorphic PAR returns the true shape when a forced pin is removed`() {
        assertEquals(2.25f, AspectRatioRules.unpinnedAspect(720, 480, 1.5f), 0.0001f)
        assertEquals(0f, AspectRatioRules.unpinnedAspect(0, 480, 1.5f), 0.0001f)
        assertEquals(
            "invalid PAR falls back to square pixels",
            AspectRatioRules.unpinnedAspect(720, 480, 1f),
            AspectRatioRules.unpinnedAspect(720, 480, -2f),
            0.0001f
        )
        val anamorphic = AspectRatioRules.quadScale(
            videoWidth = 720,
            videoHeight = 480,
            pixelWidthHeightRatio = 1.5f,
            viewWidth = 1920,
            viewHeight = 1080,
            aspectIndex = AspectRatioRules.MODE_FIT
        )
        assertScale(1f, 0.79012346f, anamorphic)
        val squareCoded = AspectRatioRules.quadScale(
            videoWidth = 720,
            videoHeight = 480,
            pixelWidthHeightRatio = 1f,
            viewWidth = 1920,
            viewHeight = 1080,
            aspectIndex = AspectRatioRules.MODE_FIT
        )
        assertScale(0.84375f, 1f, squareCoded)
    }

    @Test
    fun `stored aspect values clamp on read while the follow-global sentinel stays`() {
        assertEquals(0, AspectRatioRules.clamp(-7))
        assertEquals(4, AspectRatioRules.clamp(99))
        assertEquals(AspectRatioRules.MODE_FOLLOW_GLOBAL, AspectRatioRules.clampStoredOverride(-1))
        assertEquals(AspectRatioRules.MODE_FOLLOW_GLOBAL, AspectRatioRules.clampStoredOverride(-99))
        assertEquals(4, AspectRatioRules.clampStoredOverride(99))
        assertEquals(2, AspectRatioRules.clampStoredOverride(2))

        val prefs = source(PREFS)
        assertTrue(prefs.contains("AspectRatioRules.clampStoredOverride(prefs.aspectRatio)"))
        val appPrefs = source(APP_PREFS)
        val getter = appPrefs.substringAfter("fun getDefaultAspectRatio(context: Context): Int =")
            .substringBefore("\n    }")
        assertTrue(getter.contains("AspectRatioRules.clamp("))
    }

    // ── Explicit toggles outrank host worked memory ─────────────────────────

    @Test
    fun `anime and 24fps toggles outrank worked memory in both directions`() {
        assertTrue(
            "anime-ON opens MPV even on an Exo-worked CDN family",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = true,
                isAnime = true,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
        assertTrue(
            "the 24 fps toggle opens MPV even on an Exo-worked CDN family",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = false,
                isAnime = false,
                mpvFor24Fps1080 = true,
                fps = 23.976,
                height = 1_080,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
        assertTrue(
            "an explicit MPV choice outranks an Exo-worked family",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_MPV,
                mpvAvailable = true,
                mpvForAnime = false,
                isAnime = false,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
        assertTrue(
            "anime still outranks ExoPlayer-only",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO_ONLY,
                mpvAvailable = true,
                mpvForAnime = true,
                isAnime = true,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
        assertFalse(
            "toggles off and an Exo-worked family keep Exo",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = false,
                isAnime = false,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
        assertTrue(
            "toggles off still honor an MPV-worked family",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = false,
                isAnime = false,
                rememberedEngine = PlayerEngine.ENGINE_MPV
            )
        )
        assertFalse(
            "a non-anime title does not inherit the anime verdict",
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = true,
                isAnime = false,
                rememberedEngine = PlayerEngine.ENGINE_EXO
            )
        )
    }

    @Test
    fun `worked memory lasts for the process and is not tied to the failure TTL`() {
        HostFailureMemory.clear()
        HostFailureMemory.noteSuccess("cdn.worked.example", "mpv", 0L)
        assertEquals(
            "a worked family keeps its engine",
            "mpv",
            HostFailureMemory.workedEngineForUrl("https://edge.cdn.worked.example/x")
        )
        HostFailureMemory.noteFailure("cdn.worked.example", "exo", HostFailureMemory.TTL_MS)
        assertEquals(
            "a later failure stamp does not expire the process-life worked memory",
            "mpv",
            HostFailureMemory.workedEngineForUrl("https://edge.cdn.worked.example/x")
        )
    }

    @Test
    fun `worked memory is read after the explicit toggle arms in the launch source`() {
        val engine = source(ENGINE)
        val launch = engine.substringAfter("suspend fun prefersMpvForLaunch(")
            .substringBefore("private suspend fun prefersMpvForFilmCadence(")
        val toggleGate = launch.indexOf("if (!animeEnabled && !filmCadenceEnabled)")
        val routeArm = launch.indexOf("routeWithLaunchBudget(")
        val memoryRead = launch.indexOf("HostFailureMemory.workedEngineForUrl(")
        assertTrue("explicit toggle gate must exist", toggleGate >= 0)
        assertTrue("shared routing arm must exist", routeArm >= 0)
        assertTrue("memory read must exist", memoryRead >= 0)
        assertTrue("memory is read after the explicit toggle gate", memoryRead > toggleGate)
        assertTrue("memory is read after the routing arm", memoryRead > routeArm)
        val launchFlat = launch.replace(Regex("\\s+"), " ")
        assertTrue(
            "manual carry is consulted before stored prefs",
            launchFlat.contains(
                "if (carriedEngine == ENGINE_EXO) { " +
                    "PlaybackDecisionDiagnostics.recordRouting(RoutingReason.MANUAL_CARRY) " +
                    "return false }"
            ) &&
                launchFlat.contains(
                    "if (carriedEngine == ENGINE_MPV) { " +
                        "PlaybackDecisionDiagnostics.recordRouting(RoutingReason.MANUAL_CARRY) " +
                        "return true }"
                )
        )
    }

    @Test
    fun `worked memory is not written for live download or trailer sessions`() {
        val native = flat(NATIVE)
        assertTrue(
            native.contains(
                "if (!isLiveChannel && !isTrailerSession && downloadId == null) { HostFailureMemory.noteSuccess("
            )
        )
        assertTrue(
            native.contains(
                "if (!isLiveChannel && !isTrailerSession && downloadId == null) { HostFailureMemory.noteFailure("
            )
        )
        val mpv = flat(MPV)
        assertTrue(
            mpv.contains(
                "if (!isLiveContent && !isTrailerSession && downloadId == null) { " +
                    "com.kennyb1201.kbstream.data.player.HostFailureMemory.noteSuccess("
            )
        )
        assertTrue(
            mpv.contains(
                "if (!isLiveContent && !isTrailerSession && downloadId == null) { " +
                    "HostFailureMemory.noteFailure("
            )
        )
    }

    // ── Cross-engine one-shot + manual carry ─────────────────────────────────

    @Test
    fun `every automatic handoff consumes the one-shot cross-engine guard`() {
        val native = flat(NATIVE)
        val handoff = native.substringAfter("private fun handOffToMpv(")
            .substringBefore("private fun switchPlayerManually()")
        assertTrue(
            "automatic decoder/container/open handoffs check the same marker as open failure",
            handoff.contains(
                "if (!manual && !CrossEngineRetry.mayCross(PlaybackEngineKind.EXO, crossEngineTried)) { return false }"
            )
        )
        assertTrue(
            "decoder and container fallbacks still use handOffToMpv",
            native.contains("handOffToMpv(MpvPlayerActivity.FALLBACK_REASON_DECODER") &&
                native.contains("handOffToMpv(MpvPlayerActivity.FALLBACK_REASON_CONTAINER")
        )
        assertTrue(
            "the manual switch is the only bypass of the automatic guard",
            native.contains("FALLBACK_REASON_MANUAL, manual = true")
        )
    }

    @Test
    fun `a manual switch carries to the next episode and clears after the launch`() {
        PlayerEngine.rememberManualEngineSwitch(toMpv = true)
        assertEquals(PlayerEngine.ENGINE_MPV, PlayerEngine.peekManualEngineSwitch())
        assertTrue(
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_EXO,
                mpvAvailable = true,
                mpvForAnime = false,
                isAnime = false,
                carriedEngine = PlayerEngine.peekManualEngineSwitch()
            )
        )
        PlayerEngine.clearManualEngineSwitch()
        assertNull(PlayerEngine.peekManualEngineSwitch())

        PlayerEngine.rememberManualEngineSwitch(toMpv = false)
        assertEquals(PlayerEngine.ENGINE_EXO, PlayerEngine.peekManualEngineSwitch())
        assertFalse(
            PlayerEngine.launchPrefersMpv(
                chosenEngine = AppPreferences.PLAYER_ENGINE_MPV,
                mpvAvailable = true,
                mpvForAnime = true,
                isAnime = true,
                carriedEngine = PlayerEngine.peekManualEngineSwitch()
            )
        )

        val native = source(NATIVE)
        val mpv = source(MPV)
        val main = source(MAIN)
        assertTrue(native.contains("if (manual) PlayerEngine.rememberManualEngineSwitch(toMpv = true)"))
        assertTrue(mpv.contains("if (manual) PlayerEngine.rememberManualEngineSwitch(toMpv = false)"))
        assertTrue(mpv.contains("switchToExoPlayer(manual = true)"))
        assertTrue(main.contains("carriedEngine = if (isNextEpisodeAdvance)"))
        assertTrue(main.contains("PlayerEngine.peekManualEngineSwitch()"))
        assertTrue(main.contains("carriedEngine = carriedEngine"))
        assertTrue(main.contains("PlayerEngine.clearManualEngineSwitch()"))
    }

    // ── Aspect wiring: Exo, P5 and MPV ───────────────────────────────────────

    @Test
    fun `exo aspect apply and unpin use the shared rules and pixel aspect`() {
        val native = flat(NATIVE)
        val applyAspect = native.substringAfter("private fun applyAspectMode(index: Int)")
            .substringBefore("private fun applyResizeMode(")
        assertTrue(applyAspect.contains("val aspectIndex = AspectRatioRules.clamp(index)"))
        assertTrue(applyAspect.contains("P5ColorShader.setAspectMode(aspectIndex)"))
        assertTrue(applyAspect.contains("p5VideoGlesView.setAspectMode(aspectIndex)"))
        assertTrue(applyAspect.contains("AspectRatioRules.resizeBase(aspectIndex)"))
        assertFalse(
            "the index must never be compared with Media3 resize constants",
            applyAspect.contains("RESIZE_MODE_ZOOM")
        )
        val applyResize = native.substringAfter("private fun applyResizeMode(")
            .substringBefore("Content frame currently pinned")
        assertTrue(applyResize.contains("AspectRatioRules.forcedAspect(aspectIndex)"))
        assertTrue(applyResize.contains("AspectRatioRules.unpinnedAspect("))
        assertTrue(applyResize.contains("vs.pixelWidthHeightRatio"))
        assertTrue(
            "the stored value is clamped at read",
            native.contains("resizeModeIndex = AspectRatioRules.clamp( PlayerTitlePrefs.get(this, titleKey)?.aspectRatio")
        )
    }

    @Test
    fun `P5 shader receives the aspect index and pixel aspect`() {
        val shader = flat(P5_SHADER)
        val view = flat(P5_VIEW)
        val native = flat(NATIVE)
        assertTrue(shader.contains("fun setAspectMode(index: Int)"))
        assertTrue(shader.contains("fun setPixelAspect(ratio: Float)"))
        assertTrue(shader.contains("applyQuadScale(width, height, aspectIndex)"))
        assertTrue(shader.contains("AspectRatioRules.quadScale("))
        assertTrue(
            "reset must not lose the viewer's aspect mode",
            !shader.substringAfter("fun reset()").contains("aspectIndex")
        )
        assertTrue(view.contains("P5ColorShader.setAspectMode(index)"))
        assertTrue(view.contains("P5ColorShader.setPixelAspect(ratio)"))
        assertTrue(view.contains("requestRender()"))
        assertTrue(
            "the P5 player build binds the current aspect mode",
            native.substringAfter("if (p5GlesActive) {")
                .substringBefore("playerView.post { player.prepare() }")
                .contains("applyAspectMode(resizeModeIndex)")
        )
        assertTrue(native.contains("P5ColorShader.setPixelAspect(size.pixelWidthHeightRatio)"))
        assertTrue(native.contains("p5VideoGlesView.setPixelAspect(size.pixelWidthHeightRatio)"))
        assertTrue(native.contains("P5ColorShader.setPixelAspect(videoSize.pixelWidthHeightRatio)"))
    }

    @Test
    fun `mpv clamps its aspect read and uses the shared per-mode settings`() {
        val mpvView = flat(MPV_VIEW)
        assertTrue(mpvView.contains("val settings = AspectRatioRules.mpvSettings(index)"))
        assertTrue(mpvView.contains("MpvBackend.setPropertyString(\"video-aspect-override\", settings.videoAspectOverride)"))
        assertTrue(mpvView.contains("MpvBackend.setPropertyBoolean(\"keepaspect\", settings.keepAspect)"))
        assertTrue(mpvView.contains("MpvBackend.setPropertyDouble(\"panscan\", settings.panscan)"))
        assertTrue(
            "the saved mode is clamped at read",
            flat(MPV).contains("resizeModeIndex = AspectRatioRules.clamp( remembered?.aspectRatio?.takeIf { it >= 0 }")
        )
        assertTrue(flat(MPV).contains("resizeModeIndex = AspectRatioRules.clamp(index)"))
    }

    // ── Downloads never become network ───────────────────────────────────────

    @Test
    fun `download refuses every engine switch door including automatic fallback`() {
        val native = flat(NATIVE)
        assertTrue(
            "SWITCH is hidden for downloads",
            native.contains(
                "btnPlayerSwitch.visibility = if (PlayerEngine.isMpvAvailable(this) && !isLiveChannel && " +
                    "drmLicenseUrl == null && downloadId == null )"
            )
        )
        assertTrue(
            "External is hidden for downloads",
            native.contains(
                "btnPlayerExternal.visibility = if (PlayerEngine.externalAvailable(this) && " +
                    "!isLiveChannel && drmLicenseUrl == null && downloadId == null )"
            )
        )
        assertTrue(
            "the visibility gate is re-evaluated after live/DRM/download are read",
            native.indexOf(
                "refreshEngineSwitchVisibility()",
                native.indexOf("drmLicenseUrl = intent.getStringExtra(EXTRA_DRM_LICENSE_URL)")
            ) >= 0
        )
        assertTrue(
            "the error card's switch uses the download-aware gate",
            native.contains("private fun canHandOffToMpv(): Boolean = PlayerEngine.isMpvAvailable(this) && " +
                "!isLiveChannel && drmLicenseUrl == null && downloadId == null &&")
        )
        assertTrue(
            "the card's SWITCH visibility comes from canHandOffToMpv",
            native.contains("btnSwitchPlayer.visibility = if (canHandOffToMpv()) View.VISIBLE else View.GONE")
        )
        val handoffMpv = native.substringAfter("private fun handOffToMpv(")
            .substringBefore("private fun switchPlayerManually()")
        assertTrue(
            "the MPV handoff refuses any download before building a launch",
            handoffMpv.contains("if (downloadId != null) return false")
        )
        assertTrue(
            "the refusal precedes the intent/handoff",
            handoffMpv.indexOf("if (downloadId != null) return false") in
                0 until handoffMpv.indexOf("mpvFallbackLauncher.launch")
        )
        val handoffExternal = native.substringAfter("private fun handOffToExternal(): Boolean {")
            .substringBefore("private suspend fun canonicalHistoryParentId()")
        assertTrue(
            "the External handoff refuses any download before tracing or launching",
            handoffExternal.contains("if (downloadId != null) return false")
        )
        assertTrue(
            "the refusal precedes the external launch",
            handoffExternal.indexOf("if (downloadId != null) return false") in
                0 until handoffExternal.indexOf("externalLauncher.launch")
        )
        assertTrue(
            "the open-failure crossing also refuses downloads",
            native.substringAfter("private fun crossEngineHandOff(): Boolean {")
                .substringBefore("private fun handOffToMpv(")
                .contains("if (downloadId != null) return false")
        )
        assertTrue(
            "a downloaded session is cache-only and never falls back to network",
            native.contains("downloadSourceFactory ?: DownloadsManager.offlinePlaybackDataSourceFactory()")
        )
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun assertScale(
        expectedX: Float,
        expectedY: Float,
        actual: AspectRatioRules.QuadScale
    ) {
        assertEquals(expectedX, actual.scaleX, 0.0001f)
        assertEquals(expectedY, actual.scaleY, 0.0001f)
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun flat(relative: String): String =
        source(relative).replace(Regex("\\s+"), " ")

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
        const val ENGINE = "com/kennyb1201/kbstream/data/player/PlayerEngine.kt"
        const val PREFS = "com/kennyb1201/kbstream/data/player/PlayerTitlePrefs.kt"
        const val APP_PREFS = "com/kennyb1201/kbstream/data/settings/AppPreferences.kt"
        const val NATIVE = "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt"
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
        const val P5_SHADER = "com/kennyb1201/kbstream/ui/player/P5ColorShader.kt"
        const val P5_VIEW = "com/kennyb1201/kbstream/ui/player/P5VideoGlesView.kt"
        const val MAIN = "com/kennyb1201/kbstream/MainActivity.kt"
    }
}
