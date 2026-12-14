package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A source that never OPENED must not be a dead end on the backup engine.
 *
 * The main player walks past an unopenable source on its own (see the
 * unopenable ladder in NativePlayerActivity); the MPV engine only ever offered
 * the error card's manual button, so a session that landed here — which is
 * exactly the session whose first source was already trouble, a decoder handoff
 * or a container ExoPlayer's extractor refused — could fail to open and stop
 * there with the whole ranked list untried. The report that showed it: an
 * engine switch to MPV for a container, then "MPV could not open the stream",
 * five zero-second playback stats and four rebuilds, with 19 sources loaded.
 *
 * This pins the wiring, because an Activity that builds libmpv cannot be driven
 * in a JVM test: the callback fires ONLY for a file that never opened, the
 * advance is bounded, the card stays the outcome when the list runs out, and the
 * counter is a session counter that a file which actually opened clears.
 */
class MpvOpenFailureAdvanceContractTest {

    private val view: String by lazy { read(MPV_VIEW) }
    private val activity: String by lazy { read(MPV) }

    private fun read(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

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

    /** The text of the member starting at [signature] up to the next member. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("source missing member: $signature", start >= 0)
        val rest = source.substring(start + signature.length)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
    }

    /**
     * The handler's whole body, up to the line that closes the lambda.
     *
     * Extracted to the closing brace rather than through a fixed character
     * window: the handler has grown since (the addon outcome it now records),
     * and a budget silently cut `tryNextSource()` out of the slice - which
     * failed this pin for a reason that had nothing to do with what it pins.
     */
    private val errorHandler: String by lazy {
        // The assignment now carries a lambda label (playbackError@), so the
        // anchor stops at the `=` rather than at the brace.
        val start = activity.indexOf("view.onPlaybackError =")
        assertTrue("MpvPlayerActivity must handle the view's playback error", start >= 0)
        val rest = activity.substring(start)
        val end = Regex("\\n {8}}").find(rest)?.range?.first ?: rest.length
        rest.substring(0, end)
    }

    /**
     * The ladder itself, since spec 2026-12-14 (F3) put it in one shared
     * function: the engine's callback and the per-source open budget both walk
     * the list, and two copies of "count it, bound it, or park on the card"
     * would drift on the first edit.
     *
     * The pins below therefore read the LADDER for the rule, and the handler for
     * the fact that the callback still reaches it - which is the same contract
     * as before, anchored where the code now lives.
     */
    private val ladder: String by lazy {
        val start = activity.indexOf("private fun walkPastOpenFailure(")
        assertTrue("MpvPlayerActivity must carry the open-failure ladder", start >= 0)
        val end = activity.indexOf("private fun showSourceRetryProgress()", start)
        assertTrue("the ladder's next member moved: re-anchor this pin", end > start)
        activity.substring(start, end)
    }

    @Test
    fun `the callback means the file never opened`() {
        assertEquals(
            "onPlaybackError must be raised from exactly one place",
            1,
            view.split("onPlaybackError?.invoke(").size - 1
        )
        // ... and that one place is the shared open-failure report, which is
        // what keeps the END_FILE arm and a `loadfile` that never reached mpv
        // (no END_FILE is coming for that one) on the same card, the same
        // trace line and the same demote-and-advance ladder.
        assertTrue(
            "the one raiser is the shared open-failure report",
            view.substringAfter("private fun reportOpenFailure(reason: String?)")
                .substringBefore("override fun eventProperty(property: String) {")
                .contains("onPlaybackError?.invoke(")
        )
        // The END_FILE handler classifies its one event into four outcomes (see
        // StreamEndRules); the open-failure path is the OPEN_FAILED arm, and
        // that is where the callback may be raised from. A stream that PLAYED
        // and then died mid-file is DIED_MID_STREAM, which must NOT come through
        // here - it would demote a working add-on and walk to another source.
        val endFile = view.substringAfter("MpvEvent.MPV_EVENT_END_FILE ->")
        val slice = endFile.substring(0, endFile.indexOf("MPV_EVENT_VIDEO_RECONFIG"))
        assertTrue(
            "and only from the arm that saw END_FILE without a file to end",
            slice.contains("StreamEndRules.Verdict.OPEN_FAILED ->") &&
                slice.substringAfter("StreamEndRules.Verdict.OPEN_FAILED ->")
                    .contains("reportOpenFailure(")
        )
        assertTrue(
            "while a stream that died mid-playback goes to its own callback",
            slice.contains("StreamEndRules.Verdict.DIED_MID_STREAM ->") &&
                slice.substringAfter("StreamEndRules.Verdict.DIED_MID_STREAM ->")
                    .substringBefore("StreamEndRules.Verdict.OPEN_FAILED ->")
                    .contains("onStreamDied?.invoke(")
        )
    }

    @Test
    fun `a failed open advances before the card is shown`() {
        val rule = ladder.indexOf("shouldAdvancePastOpenFailure(")
        // The open-failure advance is the AUTOMATIC half of the manual/automatic
        // split, so it names the merged scope; the card's own button is the one
        // caller that passes a tab.
        val advance = ladder.indexOf("tryNextSource(tab = null)")
        val card = ladder.indexOf("showError(")
        assertTrue("the ladder must ask the bounded rule", rule >= 0)
        assertTrue("and use the ranked list's own next source", advance >= 0)
        assertTrue("the advance must be decided before the card", rule in 0 until card)
        assertTrue("and the card must stay what a spent ladder falls to", card > advance)
        assertTrue(
            "the engine's own callback is still a caller of that one ladder",
            errorHandler.contains("walkPastOpenFailure(")
        )
    }

    @Test
    fun `the list is checked before advancing, so the card is never unreachable`() {
        assertTrue(
            "advancing needs a source to advance TO",
            ladder.contains("hasAnotherSource = nextSourceOrNull(tab = null) != null")
        )
        assertTrue(
            "and the counter is what the bound is applied to",
            ladder.contains("sourcesTried = openFailureSourcesTried")
        )
    }

    @Test
    fun `the counter is a session counter, not per source`() {
        assertTrue(
            "MpvPlayerActivity must carry the counter across a source switch",
            activity.contains("private var openFailureSourcesTried = 0")
        )
        val fileLoaded = functionBody(activity, "private fun onFileLoaded(mediaTitle: String?) {")
        assertTrue(
            "a source that OPENED buys the next one a fresh budget",
            fileLoaded.contains("openFailureSourcesTried = 0")
        )
        val switch = functionBody(
            activity,
            "private fun switchToSource(stream: Stream, isAutoRecovery: Boolean = false) {"
        )
        assertTrue(
            "a switch resets the source's own state and must NOT reset the ladder",
            !switch.contains("openFailureSourcesTried")
        )
    }

    @Test
    fun `the advance is recorded in the diagnostics report`() {
        assertTrue(
            "a dump has to explain why no card appeared",
            ladder.contains("PlaybackEngineTrace.note(")
        )
    }

    private companion object {
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val MPV_VIEW = "com/kennyb1201/kbstream/ui/player/MpvPlayerView.kt"
    }
}
