package com.kennyb1201.kbstream.ui.streams

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The autoplay chain's fixes, pinned where a JVM test can see them (spec
 * 2026-12-11, F1-F5).
 *
 * The rules themselves are unit tested (close clocks in AutoplayDebridRound2Test,
 * the prefilter in BadgePrefilterTest, the story line in ResolveStoryTest). What
 * is left is the wiring: the reason is decided after the wait, autoplay does not
 * await badges or tabs, the true pick names itself, and the TorBox stage that
 * cost the seconds is named.
 */
class AutoplayChainContractTest {

    private val viewModel: String by lazy { read(VIEW_MODEL) }
    private val quality: String by lazy { read(QUALITY) }
    private val pick: String by lazy { read(PICK) }
    private val compiler: String by lazy { read(COMPILER) }
    private val session: String by lazy { read(SESSION) }
    private val torbox: String by lazy { read(TORBOX) }
    private val diagnostics: String by lazy { read(DIAGNOSTICS) }

    // ── F1: the reason is decided after the wait ──────────────────────────

    @Test
    fun `the close reason is read from the clock that reached zero`() {
        val close = viewModel.substringAfter("if (next == null) {")
            .substringBefore("closeReason = AutoplayDebridWait.closeReason")
        assertTrue(
            "the remainders are recomputed at the close, not reused from before the wait",
            close.contains("val closedAt = SystemClock.elapsedRealtime()")
        )
        assertTrue(
            "and the clock comes from the recomputed deadlines",
            viewModel.contains("AutoplayDebridWait.closeClock(")
        )
        assertTrue(
            "the clock word is in the line, so the reason cannot stand alone",
            quality.contains("closeClock=") && viewModel.contains("closeClock = closeClock")
        )
    }

    // ── F2: the collection line names its HEAD, the pick names itself ─────

    @Test
    fun `the collection line no longer claims the pick`() {
        assertTrue(
            "the field is the answer-order head now",
            quality.contains("head=\${describePick(head)}") &&
                quality.contains("headAddon=") &&
                quality.contains("headClass=")
        )
        assertFalse(
            "and it keeps no pick field to be confused with the row that plays",
            quality.contains("pick=\${describePick(") || quality.contains("pickWhy=")
        )
        assertFalse(
            "the reason word is computed, never a literal",
            viewModel.contains("pickWhy = \"rank\"")
        )
    }

    @Test
    fun `the true pick names itself from the list the walk is handed`() {
        assertTrue(
            "one line, from AutoplayPick, with the row, add-on, class and reason",
            pick.contains("autoplay.pick pick=") &&
                pick.contains("why=\$why") &&
                pick.contains("index=")
        )
        listOf("WHY_REMEMBERED", "WHY_BINGE", "WHY_CEILING", "WHY_BITRATE", "WHY_RANK")
            .forEach { word ->
                assertTrue("the reason word $word exists", pick.contains("const val $word"))
            }
        assertTrue(
            "and every one of them is reachable from the decision",
            pick.contains("picked !== beforeGate -> WHY_BITRATE") &&
                pick.contains("beforeGate !== plainPick -> WHY_BINGE") &&
                pick.contains("picked == null -> WHY_CEILING")
        )
        assertTrue(
            "the line reaches the report",
            diagnostics.contains("AutoplayPickTrace.lines().forEach")
        )
    }

    // ── F3: badges are off the autoplay path ──────────────────────────────

    @Test
    fun `a press-of-Play resolve does not await badges or tabs`() {
        assertTrue(
            "the path decides by the grace it was given",
            viewModel.contains("val badgesAwaited = firstResultGraceMs == null")
        )
        assertTrue(
            "and the pack is only applied when it is awaited",
            viewModel.contains("val withBadges = if (badgesAwaited) {")
        )
        assertTrue(
            "the tabs are picker work too",
            // The build stays the one off-Main pass (the test above pins its
            // marker); the autoplay branch returns early and the publication
            // below is what actually withholds them.
            viewModel.contains("if (!badgesAwaited) {") &&
                viewModel.contains("if (badgesAwaited) publishGroups(addonGroupList)")
        )
        assertTrue(
            "and an unbadged answer cannot stand as the target's finished load",
            viewModel.contains("if (resolved.complete && resolved.badgesAwaited)")
        )
    }

    @Test
    fun `the pack is cheaper per row`() {
        assertTrue(
            "the required literal is proven once per compile",
            compiler.contains("required = BadgePrefilter.requiredLiteral(pattern)")
        )
        assertTrue(
            "and the row is skipped before the regex runs",
            session.contains("if (required != null && !lowered.contains(required))") &&
                session.contains("prefilterSkips.incrementAndGet()")
        )
        assertTrue(
            "repeat fetches read a bounded memo",
            session.contains("BadgeResultMemo.get(packKey, rowText)") &&
                session.contains("BadgeResultMemo.put(packKey, rowText, result)")
        )
        assertTrue(
            "the report carries the new measurements",
            session.contains("awaitedMs=") &&
                session.contains("asyncMs=") &&
                session.contains("memoHits=") &&
                session.contains("prefilterSkips=")
        )
        assertTrue(
            "and the autoplay path's own badge line reaches the report",
            diagnostics.contains("BadgeTrace.lines().forEach")
        )
    }

    // ── F4/F5: the TorBox chain ───────────────────────────────────────────

    @Test
    fun `a fresh snapshot hit avoids mylist and a miss uses cached-only create-first`() {
        assertTrue(
            "a snapshot hit answers from the account snapshot without a full list",
            torbox.contains("snapshotTorrent(apiKey, hash)?.let { torrent ->") &&
                torbox.contains("story.account = \"snapshot\"")
        )
        assertTrue(
            "Batch A: a snapshot miss goes straight to cached-only create-first, no mylist walk",
            torbox.contains("createFirstTorrent(context, apiKey, hash, story, profileId)") &&
                !torbox.substringAfter("private suspend fun knownTorrent(")
                    .substringBefore("/**\n     * The account's entry for [hash] as the cloud snapshot")
                    .contains("findInAccount(apiKey, hash)")
        )
    }

    @Test
    fun `cached-only create-first is the pre-mint path and the file-list stage is timed`() {
        assertTrue(
            "Batch C: premint runs cached-only create-first instead of a vetoed-create line",
            torbox.contains("premint = if (premint) \"run\" else \"none\"") &&
                !torbox.contains("vetoed-create")
        )
        assertTrue(
            "and the file-list stage is timed",
            torbox.contains("story.filesMs += System.currentTimeMillis() - filesStartedAt")
        )
    }

    @Test
    fun `the chain line names every stage this file owns`() {
        assertTrue(
            viewModel.contains("autoplay.chain collectMs=\$collectMs")
        )
        assertTrue(viewModel.contains("badgeAwaitMs=") && viewModel.contains("rankMs="))
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }

    private companion object {
        const val BASE = "com/kennyb1201/kbstream"
        const val VIEW_MODEL = "$BASE/ui/streams/StreamsViewModel.kt"
        const val QUALITY = "$BASE/domain/streamengine/AutoPlayQuality.kt"
        const val PICK = "$BASE/domain/streamengine/AutoplayPick.kt"
        const val COMPILER = "$BASE/data/badges/BadgePackCompiler.kt"
        const val SESSION = "$BASE/data/badges/BadgeSession.kt"
        const val TORBOX = "$BASE/data/debrid/TorBoxResolve.kt"
        const val DIAGNOSTICS = "$BASE/data/reporting/Diagnostics.kt"
    }
}
