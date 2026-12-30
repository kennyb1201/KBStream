package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D wiring truth: DV detection on every video track (mime and codec
 * string), the picker's non-blocking anime warm-up, the single shared launch
 * budget, and the ranker's display/learned-failure DV verdict.
 */
class PlaybackTruthBatchDContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found walking up from " + System.getProperty("user.dir"))
    }

    private val engine: String
        get() = source("com/kennyb1201/kbstream/data/player/PlayerEngine.kt")

    private val viewModel: String
        get() = source("com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt")

    private val mpv: String
        get() = source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt")

    private val probe: String
        get() = source("com/kennyb1201/kbstream/ui/player/FrameRateProbe.kt")

    @Test
    fun `D1 DV detection reads mime and codec string on every video track`() {
        assertTrue(FrameRateProbe.isDolbyVisionTrack("video/dolby-vision", null))
        assertTrue("DV codec string on a video/hevc track must be detected", FrameRateProbe.isDolbyVisionTrack("video/hevc", "dvhe.08.06"))
        assertTrue(FrameRateProbe.isDolbyVisionTrack("video/hevc", "DVH1.05.06"))
        assertTrue(FrameRateProbe.isDolbyVisionTrack("video/avc", "dvav.08.06"))
        assertFalse(FrameRateProbe.isDolbyVisionTrack("video/hevc", "hvc1.2.4.L153.B0"))
        assertFalse(FrameRateProbe.isDolbyVisionTrack("video/avc", null))

        assertTrue("the probe must read the codec string", probe.contains("MediaFormat.KEY_CODECS_STRING"))
        assertTrue("every video track feeds the DV flag", probe.contains("isDolbyVisionTrack(mime, readCodecs(format))"))
        assertTrue("the video-track loop must not be first-track-only", probe.contains("if (mime.startsWith(\"video/\"))"))
        assertFalse(
            "DV detection must not be gated on the first video track",
            probe.contains("mime.startsWith(\"video/\") && videoIndex < 0")
        )
    }

    @Test
    fun `D2 and D3 picker warms anime without awaiting and launch has one shared budget`() {
        val launchAt = viewModel.indexOf("viewModelScope.launch(Dispatchers.IO)")
        val publishAt = viewModel.indexOf("PlayerEngine.publishLaunchAnime(", launchAt)
        assertTrue("the picker must start the anime warm-up in a detached coroutine", launchAt >= 0)
        assertTrue("publishLaunchAnime must run inside that concurrent launch", publishAt > launchAt)
        assertTrue(
            "the warm-up must be caught so a failed lookup cannot kill the picker",
            viewModel.substring(launchAt, minOf(viewModel.length, publishAt + 400))
                .contains("catch (e: CancellationException)")
        )
        val enginePublish = engine.substring(engine.indexOf("suspend fun publishLaunchAnime("))
        assertTrue(
            "publishLaunchAnime itself must be bounded",
            enginePublish.substring(0, enginePublish.indexOf("private suspend fun resolveLaunchAnime("))
                .contains("withTimeoutOrNull(LAUNCH_BUDGET_MS)")
        )

        assertTrue(engine.contains("internal const val LAUNCH_BUDGET_MS = 2_500L"))
        assertFalse("the old anime-only budget must be gone", engine.contains("LAUNCH_ANIME_BUDGET_MS"))
        assertTrue("one launch wrapper owns the single wait", engine.contains("routeWithLaunchBudget("))
        assertTrue(engine.contains("withTimeoutOrNull(LAUNCH_BUDGET_MS)"))
        assertTrue(
            "the head probe receives only the time left on the shared deadline",
            engine.contains("remaining = (deadlineAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)") &&
                engine.contains("budgetMs = remaining") &&
                engine.contains("budgetMs: Long = LAUNCH_BUDGET_MS")
        )
        assertTrue(
            "a timeout must fall back honestly to the default routing",
            engine.contains("launch routing verdict did not arrive within \${LAUNCH_BUDGET_MS}ms")
        )
    }

    @Test
    fun `D4 the ranker DV verdict checks display support and learned failure`() {
        listOf("resolver" to viewModel, "mpv re-rank" to mpv).forEach { (name, text) ->
            assertTrue("$name must check display DV support", text.contains("DolbyVisionCompat.displaySupportsDolbyVision"))
            assertTrue("$name must read the learned failure stamp", text.contains("AppPreferences.getDvPassthroughFailedAt"))
            assertTrue("$name must suppress inside the TTL", text.contains("dvPassthroughSuppressed"))
        }
        val now = 10_000_000L
        assertTrue(dvPassthroughSuppressed(failedAtMillis = now - 1_000L, nowMillis = now))
        assertFalse(
            dvPassthroughSuppressed(
                failedAtMillis = now - DV_PASSTHROUGH_FAILURE_TTL_MS,
                nowMillis = now
            )
        )
        assertFalse(dvPassthroughSuppressed(failedAtMillis = 0L, nowMillis = now))
    }
}
