package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 2's wiring, where pure tests cannot reach it (spec F1-F4).
 *
 * The rules are pinned in TorBoxInstantRulesTest and the walk's race in
 * AutoplayWalkTest. What is left is the shape of the call sites: the pre-mint
 * starts inside the collection grace and on the press's own scope, the walk
 * joins it instead of resolving again, the per-answer check is fired and
 * cancelled, and both report lines carry the new words.
 */
class TorBoxInstantRoundTwoContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun viewModel(): String = source(STREAMS_VM)

    private fun fetch(): String = viewModel()
        .substringAfter("private suspend fun fetch(")
        .substringBefore("/**\n     * Whether anything collected so far could be STARTED")

    private fun resolver(): String = source(RESOLVER)

    private fun walk(): String = source(WALK)

    private fun collectLoop(): String = fetch()
        .substringAfter("var fastOpenedAtMs = 0L")
        .substringBefore("outcomes.close()")

    // ── F1: the pre-mint ────────────────────────────────────────────────────

    @Test
    fun `the pre-mint starts when the fast-good window opens, inside the loop`() {
        val loop = collectLoop()
        assertTrue(
            "the head that earns the window is the head that is pre-minted",
            loop.contains("fastOpenedAtMs = SystemClock.elapsedRealtime()")
        )
        assertTrue(
            "cached-only premint always starts for a cached hash head (Batch C)",
            loop.contains("TorBoxInstantRules.shouldPremint(goodHead)")
        )
        assertFalse(
            "the old may-create variable is gone from the collection",
            fetch().contains("premintMayCreate")
        )
        assertTrue(
            "the kids/setting account-write fence is wired into premint",
            loop.contains("TorBoxResolve.mayCreate")
        )
        assertTrue("the caller's scope starts the work", loop.contains("onPremintHead(goodHead)"))
    }

    @Test
    fun `the press starts the pre-mint on its own scope`() {
        val activity = source(MAIN_ACTIVITY)
        assertTrue(
            "the resolve is handed the hook",
            activity.contains("onPremintHead = { row -> launch { TorBoxResolve.premint(context, row, torBoxRequest) } }")
        )
    }

    @Test
    fun `one resolve per hash - the walk joins the pre-mint`() {
        val body = resolver()
            .substringAfter("private suspend fun prepare(")
            .substringBefore("private suspend fun resolveHash(")
        assertTrue("the hash path goes through the single flight", body.contains("flights.run("))
        assertTrue(
            "the flight wraps the whole resolve, not just the link call",
            Regex(
                "resolveHash\\(\\s*context, stream, hash, request, premint, approvedCreate,\\s*" +
                    "resolveProfile, resolveApiKey\\s*\\)"
            ).containsMatchIn(body)
        )
        assertTrue(
            "a joined run is reported as the pre-mint hit",
            body.contains("premint = if (url != null) \"hit\" else \"miss\"")
        )
        assertTrue(
            "a completed pre-mint is reused through the link memo too",
            body.contains("if (entry.premint)")
        )
    }

    @Test
    fun `the resolver can name whether a resolve would create`() {
        val body = resolver().substringAfter("fun mayCreate(")
            .substringBefore("/**\n     * The shared body of")
        assertTrue("off by setting means never", body.contains("getTorboxResolveCreate"))
        assertTrue("a memo entry means nothing to create", body.contains("TorBoxResolveMemo.usable"))
        assertTrue("an account snapshot entry means nothing to create", body.contains("snapshotTorrent(apiKey, hash)"))
        assertTrue("only then may a create happen", body.trimEnd().endsWith("return true\n    }"))
    }

    @Test
    fun `a pre-mint that nothing plays does not count a play`() {
        assertTrue(
            "the funnel stays what it was: a link the viewer did not play is not a play",
            resolver().contains("if (played != null && !premint) TorBoxFunnel.played()")
        )
        assertTrue(
            "the caller that uses the link counts it instead",
            resolver().substringAfter("private suspend fun prepare(")
                .contains("if (url != null) TorBoxFunnel.played()")
        )
    }

    // ── F2: the race ────────────────────────────────────────────────────────

    @Test
    fun `the walk races only the pair the rule allows`() {
        val body = walk().substringAfter("val hashCandidate =")
            .substringBefore("val sliceMs =")
        assertTrue("a rival is the next row the pick would reach", body.contains("pick(rest)"))
        assertTrue("the caller's rule decides", body.contains("canRace(candidate, rival)"))
        assertTrue("one attempt charges the whole race", body.contains("attempts++"))
        assertTrue("the first link wins", body.contains("raceTopTwo(candidate, second, resolve)"))
        assertTrue("and the outcome is reported", body.contains("onRace(\"won\")") && body.contains("onRace(\"lost\")"))
        assertFalse("the race must not charge a second attempt", body.contains("attempts++\n                attempts++"))
    }

    @Test
    fun `every autoplay walk passes the race rule`() {
        listOf(MAIN_ACTIVITY, STREAMS_SCREEN, MOBILE_SCREEN).forEach { path ->
            val body = source(path)
            assertTrue("$path builds the rule", body.contains("TorBoxInstantRules.canRace("))
            assertTrue("$path reports the race", body.contains("onRace = TorBoxResolve::noteRace"))
        }
        assertTrue(
            "a press that named a row never races",
            source(MAIN_ACTIVITY).contains("tappedRow == null &&")
        )
    }

    @Test
    fun `the race notes its outcome on the resolve line`() {
        assertTrue(
            resolver().contains("TorBoxTrace.note(ResolveStory(race = outcome, outcome = \"raced\").line())")
        )
        val story = source("com/kennyb1201/kbstream/data/reporting/ResolveStory.kt")
        assertTrue("the line carries the pre-mint word", story.contains("premint=\$premint"))
        assertTrue("and the race word only when raced", story.contains("race=\$race"))
    }

    // ── F3: the per-answer cached check ─────────────────────────────────────

    @Test
    fun `each answer fires one batched check for its new hashes`() {
        val loop = collectLoop()
        assertTrue(
            "only the autoplay route asks during collection",
            loop.contains("if (firstResultGraceMs != null) {")
        )
        assertTrue(
            "the answer's own rows are the input",
            loop.contains("rows = answer.streams")
        )
        assertTrue(
            "deduped against what this press already asked",
            loop.contains("alreadyAsked = askedHashes")
        )
        assertTrue(
            "capped at the badge pass's scope",
            loop.contains("TorBoxInstantRules.MAX_COLLECT_CHECKED - askedHashes.size")
        )
        assertTrue(
            "one batched call, not one per hash",
            loop.contains("TorBoxClient.checkCached(getApplication(), fresh)")
        )
    }

    @Test
    fun `the collection stops its checks when it closes or the press is cancelled`() {
        val loop = collectLoop()
        assertTrue("they are cancelled in a finally", loop.contains("} finally {"))
        assertTrue("every launched check is stopped", loop.contains("answerChecks.forEach { it.cancel() }"))
    }

    @Test
    fun `the autoplay line counts what was checked`() {
        val loop = collectLoop()
        assertTrue(loop.contains("cachedChecked += fresh.size"))
        assertTrue(loop.contains("cachedChecked = cachedChecked"))
        assertTrue(
            source("com/kennyb1201/kbstream/domain/streamengine/AutoPlayQuality.kt")
                .contains("cachedChecked=\$cachedChecked")
        )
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

    private companion object {
        const val RESOLVER = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val WALK = "com/kennyb1201/kbstream/domain/streamengine/AutoplayWalk.kt"
        const val STREAMS_VM = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
        const val MAIN_ACTIVITY = "com/kennyb1201/kbstream/MainActivity.kt"
        const val STREAMS_SCREEN = "com/kennyb1201/kbstream/ui/streams/StreamsScreen.kt"
        const val MOBILE_SCREEN = "com/kennyb1201/kbstream/ui/mobile/StreamsScreenMobile.kt"
    }
}
