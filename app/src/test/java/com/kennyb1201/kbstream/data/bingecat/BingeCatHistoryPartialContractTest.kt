package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A walk that cannot finish still answers ONE title, but never the timeline
 * (spec 2026-12-02).
 *
 * The 13:10 field paste reads `bingecat ... cached=... watched 18` beside
 * `historyWalk=5 historyPages=52 historyCached=0` and `last_error=429`. The
 * one-page badge read answered every time, so the account was never cold, but
 * the walk kept dying around its tenth page: a full timeline is refused when a
 * page fails (m24), nothing was cached, and every Detail open asked a leg that
 * could not answer.
 *
 * [BingeCatRepository.watchedHistoryPartial] is the third answer - the pages
 * that DID land. What is pinned here is exactly why it is safe: it carries the
 * resume's own guards (mapping, profile, token, one cache window), it answers
 * only through the per-title fold, and it never becomes the cached timeline
 * the rails read.
 */
class BingeCatHistoryPartialContractTest {

    private val repository by lazy { source(REPOSITORY) }

    @Test
    fun `the partial is the walk's own, for this mapping and profile`() {
        val partial = functionBody("fun watchedHistoryPartial(")

        assertTrue(
            "another account's pages must never answer this one",
            partial.contains("held.matches(mapped, activeProfile, cacheToken())")
        )
        assertTrue(
            "and the same readiness and scope gates the walk itself has",
            partial.contains("if (!isReady()) return null") &&
                partial.contains("BingeCatWriteRules.hasHistoryReadScope(store.scope())")
        )
        assertTrue(
            "a partial past one cache window is not a place to start from, the " +
                "same rule the walk's resume applies",
            partial.contains("nowMs - held.firstLandedAtMs < CACHE_TTL_MS")
        )
        assertTrue(
            "and the disk record it falls back to carries the same two ids and " +
                "the same window, so a prefix is never attributed to another " +
                "profile by the launch that reads it",
            partial.contains("stored.mappedId != mapped || stored.profileId != activeProfile") &&
                partial.contains("nowMs - stored.fetchedAtMs >= CACHE_TTL_MS")
        )
    }

    @Test
    fun `a partial is asked for one title, never served as the timeline`() {
        val partial = functionBody("fun watchedHistoryPartial(")

        assertTrue(
            "the caller's own fold is the only answer shape",
            partial.contains("bingeCatWatchedSnapshot(held.items)")
        )
        assertTrue(
            "and nothing landed is null, not an empty timeline",
            partial.contains("held.items.isNotEmpty()") &&
                partial.contains("if (stored.snapshot.shows.isEmpty()) return null")
        )
        // m24 is the rule this method must not break: a stored partial would
        // answer every later caller as if it were the whole history, hiding
        // cards the evidence supports.
        assertTrue(
            "a partial is NEVER written to, or read as, the walked-history cache",
            !partial.contains("cachedWatchedHistory =") &&
                !partial.contains("diskCache.writeWatchedHistory") &&
                !partial.contains("diskCache.readWatchedHistory") &&
                !partial.contains("writeFailureAtMs")
        )
        assertTrue(
            "the complete-walk cache path is untouched beside it",
            repository.contains("cachedWatchedHistory = walked") &&
                repository.contains("diskCache.writeWatchedHistory(it, walked)")
        )
    }

    @Test
    fun `the prefix outlives the process, in a record of its own`() {
        // The 15:41 paste: `historyPages=52 historyCached=0` is a walk past its
        // 5,000-entry ceiling, so there is never a complete timeline to read and
        // the prefix died with every process - which meant the first Detail open
        // of every launch re-bought thirteen pages into the same 429.
        val persist = functionBody("private suspend fun persistWatchedPrefix(")

        assertTrue(
            "the held walk's pages go to disk under the walk's own guards",
            persist.contains("held.matches(mapped, activeProfile, token)") &&
                persist.contains("diskCache.writeWatchedPrefix(")
        )
        assertTrue(
            "stamped with the walk's first landed page, so memory and disk expire " +
                "together instead of the file outliving its window",
            persist.contains("fetchedAtMs = held.firstLandedAtMs")
        )
        assertTrue(
            "and written only when the walk grew, so a ceiling-held walk does not " +
                "re-encode the same rows for every caller",
            persist.contains("held.pagesFetched <= watchedPrefixPages")
        )
        assertTrue(
            "it is written off the caller's thread: five thousand rows on a 1.9GB box",
            persist.contains("withContext(Dispatchers.IO)")
        )
        // The two outcomes that hold a place are the two that write; a complete
        // walk SUPERSEDES the prefix, so it must clear it rather than leave an
        // older prefix answering beside a fresher timeline.
        assertTrue(
            "a failed walk keeps what it landed",
            repository.substringAfter("BingeCatHistoryWalk.Outcome.Failed ->")
                .substringBefore("// m24")
                .contains("persistWatchedPrefix(mapped, activeProfile, token)")
        )
        assertTrue(
            "a truncated one does too",
            repository.substringAfter("BingeCatHistoryWalk.Outcome.Truncated ->")
                .substringBefore("}")
                .contains("persistWatchedPrefix(mapped, activeProfile, token)")
        )
        assertTrue(
            "and a complete walk clears it, because the timeline covers every " +
                "title the prefix could answer",
            repository.substringAfter("BingeCatHistoryWalk.Outcome.Complete ->")
                .substringBefore("BingeCatHistoryWalk.Outcome.Failed")
                .contains("diskCache.clearWatchedPrefix()")
        )
        assertTrue(
            "a landed local write clears it too: a queued replay that lands moves " +
                "the pages the prefix was read from",
            functionBody("private fun forgetWatchedHistory(")
                .contains("diskCache.clearWatchedPrefix()")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun functionBody(signature: String): String {
        val start = repository.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val brace = repository.indexOf('{', start)
        assertTrue("no body for function: $signature", brace >= 0)
        val rest = repository.substring(brace + 1)
        var depth = 1
        var index = 0
        while (index < rest.length && depth > 0) {
            when (rest[index]) {
                '{' -> depth += 1
                '}' -> depth -= 1
            }
            index += 1
        }
        return rest.substring(0, index - 1)
    }

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    if (file.isFile) return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        const val REPOSITORY =
            "com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt"
    }
}
