package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A parked BingeCat leg answers from the last good read (2026-12-02).
 *
 * The field report was a TV whose episode cards were bare beside a lit eye,
 * with `bingecat=no-answer` in the paste: the leg that carries that viewer's
 * own marks could not read (a 429 park over a walked timeline with nothing
 * cached for the active profile), so a cold page had no set to draw. The eye
 * does not have that problem because it reads a persisted row.
 *
 * What is pinned is the wiring that gives the ticks the same durability: a null
 * snapshot falls back to the per-title store, an ANSWERED read writes it, a
 * failed read never writes (its emptiness must not stamp over a set the title
 * already has), the store is profile-scoped, and the trace says `cached` so a
 * replayed set is never read as a live answer.
 */
class DetailBingeCatTickFallbackContractTest {

    private val viewModel by lazy { source(VIEW_MODEL) }

    @Test
    fun `a leg that cannot answer is served the title's last good set`() {
        val read = functionBody("private suspend fun readBingeCatWatchedEpisodes(")

        assertTrue(
            "the snapshot is still the read, and the fallback only answers when " +
                "it is null",
            read.contains("bingecatRepository.watchedHistorySnapshot()")
        )
        val nullBranch = read.substringAfter("if (snapshot == null)", "")
            .substringBefore("val episodes")
        assertTrue(
            "a null snapshot must consult the per-title store",
            nullBranch.contains("fallback.load(parentId)")
        )
        assertTrue(
            "and the answer must be marked as replayed, so the trace does not " +
                "claim the leg read it",
            nullBranch.contains("bingecatAnswerOrigin = \"cached\"")
        )
    }

    @Test
    fun `a walk that cannot finish still answers from the pages it landed`() {
        // The 2026-12-02 13:10 paste: `cached=... watched 18` beside
        // `historyWalk=5 historyPages=52 historyCached=0`. The badge read
        // answered, the WALK never finished, and because the store above only
        // fills from ANSWERED reads it was still empty - so the leg still said
        // no-answer. The landed prefix is the third answer.
        //
        // Since the 15:41 paste it is asked FIRST, before the snapshot: that call
        // is the one that can run a walk, and on this account the walk is past a
        // ceiling it can never cross, so the old order made every Detail open buy
        // thirteen pages of `last_error=429` before it could tick anything.
        val read = functionBody("private suspend fun readBingeCatWatchedEpisodes(")

        val partialAt = read.indexOf("bingecatRepository.watchedHistoryPartial()")
        val snapshotAt = read.indexOf("bingecatRepository.watchedHistorySnapshot()")
        assertTrue(
            "the prefix is asked before the call that may walk",
            partialAt >= 0 && snapshotAt > partialAt
        )
        assertTrue(
            "and it answers this one title through the caller's own fold",
            read.contains("partial.watchedEpisodesFor(ids)")
        )
        assertTrue(
            "marked `partial`, never passed off as a walk",
            read.contains("bingecatAnswerOrigin = \"partial\"")
        )
        assertTrue(
            "nothing landed is still a no-answer, not an empty set: an empty " +
                "set would overwrite the title's real ticks, so the leg falls " +
                "through to the snapshot and the per-title store unchanged",
            read.contains("if (landed.isNotEmpty())") &&
                read.contains("if (snapshot == null)")
        )
    }

    @Test
    fun `only an answered read writes the store`() {
        val read = functionBody("private suspend fun readBingeCatWatchedEpisodes(")
        val answered = read.substringAfter("val episodes =")

        assertTrue(
            "the answered set is what survives a later park",
            answered.contains("fallback.save(parentId, episodes)")
        )
        // The landed pages ARE an answer (a newest-first prefix), so they are
        // saved - but only inside the branch that has something to save.
        // Emptiness still never writes: that would stamp over this title's set.
        assertTrue(
            "a prefix that says nothing about this title must not record " +
                "emptiness over a set it already has",
            !read.substringBefore("if (landed.isNotEmpty())").contains("fallback.save(")
        )
        assertTrue(
            "and a salvaged prefix is saved, so the next open costs no walk",
            read.substringAfter("if (landed.isNotEmpty())")
                .substringBefore("return answer")
                .contains("fallback.save(parentId, answer)")
        )
        assertTrue(
            "it is UNIONED with this title's last set, never substituted for it: " +
                "a newest-first prefix knows only a long show's recent episodes, " +
                "and replacing the set would drop the older tick the title had",
            read.substringAfter("if (landed.isNotEmpty())")
                .substringBefore("return answer")
                .contains("landed + runCatching { fallback.load(parentId) }.getOrNull().orEmpty()")
        )
    }

    @Test
    fun `the store belongs to the profile, not the device`() {
        // An expression-bodied builder, so the needle is its whole declaration.
        val store = viewModel.substringAfter("private fun bingecatTickFallback()")
            .substringBefore("private suspend fun readBingeCatWatchedEpisodes(")

        assertTrue(
            "one profile's last good read must never draw another profile's ticks",
            store.contains("ProfileStorage.activeProfileId(app)")
        )
        assertTrue(
            "and it lives in the app's own files, beside the other per-profile stores",
            store.contains("\"watched_ticks\"")
        )
    }

    @Test
    fun `the cache file cannot grow without bound`() {
        val rules = source(
            "com/kennyb1201/kbstream/data/watched/WatchedTickFallback.kt"
        )

        assertTrue(
            "a device that watches everything still has a small file",
            rules.contains("const val MAX_TITLES")
        )
        assertTrue(
            "and a set past its life stops standing in for a live read",
            rules.contains("const val TTL_MS")
        )
        assertTrue(
            "the write is atomic, so a load racing it sees one whole file",
            rules.contains("renameTo(file)")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun functionBody(signature: String): String {
        val start = viewModel.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val brace = viewModel.indexOf('{', start)
        assertTrue("no body for function: $signature", brace >= 0)
        val rest = viewModel.substring(brace + 1)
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
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"
    }
}
