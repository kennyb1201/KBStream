package com.kennyb1201.kbstream.data.debrid

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TorBox Instant round 3 (spec 2026-12-13): the memo trusts its entries for a
 * week, and the cached-answer warm fires once per landing instead of again at
 * every press.
 *
 * F1's own rules are pinned by behaviour in [TorBoxResolveMemoTest]; this file
 * pins what round 3 changed around them - the warm's skip rule (pure, below),
 * the wiring that has to honour it, and the two names the paste reads.
 */
class TorBoxInstantRoundThreeContractTest {

    private val hour = 60 * 60_000L

    // ── F2: the warm asks only when an answer is missing or stale ───────────

    @Test
    fun `a landing whose hashes are all answered asks nothing`() {
        assertTrue(
            "two hashes answered ten minutes ago need no request",
            TorBoxWarmRule.answersAll(
                learnedAtMs = mapOf("aaa" to 1_000L, "bbb" to 2_000L),
                hashes = listOf("aaa", "bbb"),
                nowMs = 2_000L + 10 * 60_000L,
                ttlMs = hour
            )
        )
    }

    @Test
    fun `one missing or one stale hash is a reason to ask`() {
        assertFalse(
            "a hash with no answer is the batch's whole purpose",
            TorBoxWarmRule.answersAll(
                learnedAtMs = mapOf("aaa" to 1_000L),
                hashes = listOf("aaa", "bbb"),
                nowMs = 2_000L,
                ttlMs = hour
            )
        )
        assertFalse(
            "an answer older than TorBox's own hour is not an answer",
            TorBoxWarmRule.answersAll(
                learnedAtMs = mapOf("aaa" to 0L),
                hashes = listOf("aaa"),
                nowMs = hour + 1,
                ttlMs = hour
            )
        )
        assertFalse(
            "and a stamp in the future is a wrong clock, not evidence",
            TorBoxWarmRule.answersAll(
                learnedAtMs = mapOf("aaa" to 5_000L),
                hashes = listOf("aaa"),
                nowMs = 1_000L,
                ttlMs = hour
            )
        )
        assertFalse(
            "no hashes is not a landing: the caller's size gate already returned",
            TorBoxWarmRule.answersAll(
                learnedAtMs = emptyMap(),
                hashes = emptyList(),
                nowMs = 1_000L,
                ttlMs = hour
            )
        )
    }

    @Test
    fun `the warm skips on the memo, before it asks the account`() {
        val prefetch = resolve()
            .substringAfter("suspend fun prefetchCached(")
            .substringBefore("/**\n     * The CDN link for one file of a cloud row")
        val sizeGate = prefetch.indexOf("if (hashes.size < 2) return")
        val skip = prefetch.indexOf("if (TorBoxClient.answersAll(hashes)) {")
        val request = prefetch.indexOf("TorBoxClient.checkCached(context, hashes)")
        assertTrue("the size gate is first", sizeGate in 0 until skip)
        assertTrue("the skip sits between it and the request", skip in 0 until request)
        assertTrue(
            "and the skip says so in the trace, without hashes",
            prefetch.contains("cached prefetch skipped: \${hashes.size} hashes already answered")
        )
        assertTrue(
            "still best-effort and still cancellable",
            prefetch.contains("runCatchingCancellable {") &&
                prefetch.contains("Log.w(TAG, \"cached prefetch failed:")
        )
        assertFalse(
            "the skip is not a cache of its own: no second store to go stale",
            prefetch.contains("ConcurrentHashMap") || prefetch.contains("SharedPreferences")
        )
    }

    @Test
    fun `the picker warms its landing once, before the viewer presses`() {
        val picker = source(VIEW_MODEL)
        val landing = picker
            .substringAfter("val markedStreams = TorBoxCachedBadges.mark(withBadges, knownCached)")
            .substringBefore("// Per-add-on groupings for the picker's tabs")
        assertTrue(
            "the warm is launched with the picker's landing",
            landing.contains("if (badgesAwaited) {") &&
                landing.contains("viewModelScope.launch {") &&
                landing.contains("TorBoxResolve.prefetchCached(getApplication(), withBadges)")
        )
        assertTrue(
            "the scope is the screen's, so leaving it cancels the warm",
            landing.contains("viewModelScope.launch")
        )
        assertTrue(
            "and it is fire-and-forget: the landing never joins it",
            !landing.contains(".join()") && !landing.contains("awaitAll")
        )
        assertFalse(
            "no new setting and no new switch",
            landing.contains("getTorboxWarm") || landing.contains("AppPreferences.")
        )
    }

    // ── F1: what the paste must be able to read ────────────────────────────

    @Test
    fun `a resolve names whether the memo answered, and how old it was`() {
        val body = resolve()
        assertTrue(
            "a hit carries its age in hours, and nothing that identifies the hash",
            body.contains("story.memo = \"hit\"") &&
                body.contains("story.memoAgeHours = (now - usableMemo.atMs)")
        )
        assertTrue(
            "a read that could not be used says miss, not nothing",
            body.contains("story.memo = \"miss\"")
        )
        val story = source(STORY)
        assertTrue(
            "and the line prints it, counts and ages only",
            story.contains("\"hit\" -> \" memo=hit age=\${memoAgeHours}h\"") &&
                story.contains("\"miss\" -> \" memo=miss\"")
        )
        assertFalse(
            "a resolve that never read the memo adds nothing to the line",
            story.contains("else -> \" memo=")
        )
    }

    @Test
    fun `the memo is still scoped by key fingerprint and profile`() {
        val memo = source(MEMO)
        assertTrue(
            "a key change must miss every entry",
            memo.contains("fun scopeKey(apiKey: String, profileId: String?): String =") &&
                memo.contains("torboxKeyFingerprint(apiKey)")
        )
        assertTrue("seven days", memo.contains("const val TTL_MS = 7 * 24 * 60 * 60_000L"))
        assertTrue("five hundred entries", memo.contains("const val MAX_ENTRIES = 500"))
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun resolve(): String = source(RESOLVER)

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val RESOLVER = "com/kennyb1201/kbstream/data/debrid/TorBoxResolve.kt"
        const val MEMO = "com/kennyb1201/kbstream/data/debrid/TorBoxResolveMemo.kt"
        const val STORY = "com/kennyb1201/kbstream/data/reporting/ResolveStory.kt"
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/streams/StreamsViewModel.kt"
    }
}
