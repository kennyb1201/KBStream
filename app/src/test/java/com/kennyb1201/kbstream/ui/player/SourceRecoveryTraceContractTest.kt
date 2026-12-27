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
    private val session by lazy { source("com/kennyb1201/kbstream/ui/player/SourceAddonSession.kt") }

    @Test
    fun `the exo engine names every automatic pick`() {
        assertTrue(
            "the walk that moves to the next source writes the decision",
            native.contains("private fun tryNextSource(") &&
                native.contains("noteRecoveryChoice(index, nextStream, tab, downshiftFrom)")
        )
        assertTrue(
            "with the position in the list",
            native.contains("append('#').append(index + 1).append('/').append(sources.size)")
        )
        assertTrue(
            "and the ranker's own words for the row, so a paste shows why it " +
                "ranked where it did",
            native.contains("StreamRanker.explain(") &&
                native.contains("preferredLanguage = AppLanguage.preferredContentLanguage(this)")
        )
    }

    @Test
    fun `the rows stepped over between the current source and the pick are named`() {
        val trace = native.substringAfter("private fun noteRecoveryChoice(")
            .substringBefore("private fun probeHeadOfRankedList")
        assertTrue(
            "the walk itself describes them, so a sunk row and a dead-add-on row " +
                "are told apart rather than both reading 'skipped'",
            trace.contains("SourceAddonSession.passedAbove(") &&
                session.contains("\"hash-row\"") &&
                session.contains("\"dead-addon\"") &&
                session.contains("StreamRanker.isKnownBadStream(row, preferredLanguage) -> \"sunk\"")
        )
        assertTrue(
            "and the list is the rows between the source being left and the pick",
            trace.contains("fromIndex = currentSourceIndex + 1") &&
                trace.contains("landed = index")
        )
        assertTrue(
            "a tab-scoped advance reports none of them: they were not its to pass",
            trace.contains("if (tab != null) {") &&
                trace.contains("emptyList()")
        )
        assertTrue(
            "and the MPV engine's crossing line carries the same list",
            mpv.contains("val above = SourceAddonSession.passedAbove(") &&
                mpv.contains("append(\" · above: \").append(above.joinToString(\", \"))")
        )
    }

    @Test
    fun `a dead add-on mark cannot make recovery cross into the sunk class`() {
        assertTrue(
            "the walk asks for the ranker's verdict per row",
            native.contains("sunk = { i ->") &&
                native.contains("StreamRanker.isKnownBadStream(") &&
                native.contains("AppLanguage.preferredContentLanguage(this)") &&
                mpv.contains("sunk = { i ->")
        )
        val walk = session.substringAfter("fun nextIndex(")
            .substringBefore("fun passedAbove(")
        assertTrue(
            "an honest row is picked even when its add-on is marked dead, " +
                "because that mark names a different link",
            walk.contains("for (i in fromIndex until addons.size) {") &&
                walk.contains("if (!sunk(i)) return i")
        )
        assertTrue(
            "and the sunk class is only reached after the honest passes",
            walk.indexOf("if (!sunk(i) && !isDead(addons, i, dead)) return i") in 0 until
                walk.indexOf("if (!sunk(i)) return i")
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
