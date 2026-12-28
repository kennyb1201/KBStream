package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B sweep: every playback live/catch-up/VOD branch goes through
 * [PlaybackContentKind]. A raw channel comparison in a player path treats a
 * catch-up recording as live and silently drops scrub, resume and add-on
 * subtitles.
 */
class PlaybackContentKindSweepContractTest {

    private val playerSources: List<Pair<String, String>> by lazy {
        val root = findSourceRoot()
        listOf(
            "NativePlayerActivity.kt",
            "MpvPlayerActivity.kt",
            "ExternalPlayerActivity.kt",
            "AddonSubtitles.kt",
            "NextSourcePrewarm.kt",
            "PlayerChrome.kt",
            "PlayerEpisodePicker.kt"
        ).map { name ->
            val file = File(root, "com/kennyb1201/kbstream/ui/player/$name")
            assertTrue("source missing: $file", file.isFile)
            name to file.readText()
        }
    }

    @Test
    fun `player sources do not compare parentType or contentType to channel directly`() {
        val raw = listOf(
            "parentType == \"channel\"",
            "parentType != \"channel\"",
            "parentType.equals(\"channel\"",
            "contentType == \"channel\"",
            "contentType != \"channel\""
        )
        playerSources.forEach { (name, source) ->
            raw.forEach { pattern ->
                assertFalse("$name still has a raw channel check: $pattern", source.contains(pattern))
            }
        }
    }

    @Test
    fun `catch-up sessions are classified as VOD before subtitles and prewarm decide`() {
        val addon = source("AddonSubtitles.kt")
        assertTrue(
            "addon subtitle discovery must classify with the catch-up flag",
            addon.contains("if (PlaybackContentKind.isLive(parentType, catchUp)) {") &&
                addon.contains("finishDiscovery()")
        )
        val external = source("ExternalPlayerActivity.kt")
        assertTrue(
            "external subtitle offers must use the session's live verdict",
            external.contains("if (isLiveChannel) return emptyList()")
        )
        val prewarm = source("NextSourcePrewarm.kt")
        assertTrue(
            "prewarm must refuse through the shared table, not a raw string",
            prewarm.contains("return PlaybackContentKind.isVod(contentType)")
        )
    }

    @Test
    fun `MPV episodes and PiP next actions use the live verdict`() {
        val mpv = source("MpvPlayerActivity.kt")
        assertTrue(mpv.contains("!isLiveContent && parentType.equals(\"series\", ignoreCase = true)"))
        assertTrue(mpv.contains("nextAvailable = !isLiveContent &&"))
    }

    @Test
    fun `G3 MPV downshift is live-free and prefers a genuine step down`() {
        val mpv = source("MpvPlayerActivity.kt")
        val downshift = mpv
            .substringAfter("private fun onMpvBufferingChanged(buffering: Boolean) {")
            .substringBefore("Runs once per file load, MPV_NO_VIDEO_GRACE_MS after it opened.")
        assertTrue(
            "live channels must not run the VOD downshift ladder",
            downshift.contains("if (isLiveContent) return")
        )
        assertTrue(
            "the downshift must ask for a genuine step down from the playing row",
            downshift.contains("nextSourceOrNull(tab = null, downshiftFrom = downshiftFrom)")
        )
        assertTrue(
            "the walk must prefer a genuine step down when a reference is given",
            mpv.contains("SourceAddonSession.isGenuineStepDown(it, downshiftReference)")
        )
        assertTrue(
            "live sessions must not teach the learned bitrate ceiling",
            mpv.contains("private fun noteQualifiedStallForCeiling() {\n        if (isLiveContent) return") &&
                mpv.contains("if (isLiveContent || ceilingStallSeen || ceilingWritten) return")
        )
        assertTrue(
            "the main player's qualified-stall ceiling writer is live-gated too",
            source("NativePlayerActivity.kt")
                .contains("private fun noteQualifiedStallForCeiling() {\n        if (isLiveChannel) return")
        )
    }

    private fun source(name: String): String =
        playerSources.first { it.first == name }.second

    private fun findSourceRoot(): File {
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
}
