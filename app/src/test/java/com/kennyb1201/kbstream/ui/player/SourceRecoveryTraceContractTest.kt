package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An automatic source pick says where it landed and why it passed the rows
 * above it (spec 2026-12-08 addendum, second paste).
 *
 * The 2026-12-09 report: `source switch auto index=11/18` landed on a
 * `DUBBED/PL` row while an English row sat at 16/18. The session trace carried
 * the index and the label, and nothing about the walk - so whether rows 12-15
 * were tried and failed, or stepped over as dead add-ons or hash rows, could not
 * be told from the paste. The MPV engine has written its crossing line since
 * 2026-12-08; the ExoPlayer engine, which is the one a TCL box runs, wrote
 * nothing at all.
 *
 * These pin both engines: a pick is one line, a pick inside the sunk class says
 * `crossing`, and the line reaches the diagnostics paste rather than only
 * logcat.
 */
class SourceRecoveryTraceContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val native by lazy { source("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt") }
    private val mpv by lazy { source("com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt") }

    @Test
    fun `the exo engine names every automatic pick`() {
        assertTrue(
            "the walk that moves to the next source writes the decision",
            native.contains("private fun tryNextSource(") &&
                native.contains("noteRecoveryChoice(index, nextStream, tab)")
        )
        assertTrue(
            "with the position in the list",
            native.contains("append('#').append(index + 1).append('/').append(sources.size)")
        )
        assertTrue(
            "and the ranker's own words for the row, so a paste shows why it " +
                "ranked where it did",
            native.contains("StreamRanker.explain(picked)")
        )
    }

    @Test
    fun `the rows stepped over between the current source and the pick are named`() {
        val trace = native.substringAfter("private fun noteRecoveryChoice(")
            .substringBefore("private fun probeHeadOfRankedList")
        assertTrue(
            "a hash row and a dead add-on are told apart",
            trace.contains("\"hash-row\"") && trace.contains("\"dead-addon\"")
        )
        assertTrue(
            "and the list is the rows between the source being left and the pick",
            trace.contains("(currentSourceIndex + 1 until index).map { position ->")
        )
        assertTrue(
            "a tab-scoped advance reports none of them: they were not its to pass",
            trace.contains("if (tab != null || index <= currentSourceIndex + 1)") &&
                trace.contains("emptyList()")
        )
    }

    @Test
    fun `crossing into the sunk class is said out loud on both engines`() {
        assertTrue(
            "the exo engine's pick says it was the last thing left",
            native.contains("\"no honest source left, crossing to \"") &&
                native.contains("if (crossing) Log.i(\"PLAYER\", line)")
        )
        assertTrue(
            "and the MPV engine keeps its own line",
            mpv.contains("source recovery: no honest source left, crossing to ")
        )
    }

    @Test
    fun `the line reaches the diagnostics paste, not only logcat`() {
        val trace = native.substringAfter("private fun noteRecoveryChoice(")
            .substringBefore("private fun probeHeadOfRankedList")
        assertTrue(
            "a television has no logcat, so the session trace carries it",
            trace.contains("PlaybackSessionTrace.note(line)")
        )
    }
}
