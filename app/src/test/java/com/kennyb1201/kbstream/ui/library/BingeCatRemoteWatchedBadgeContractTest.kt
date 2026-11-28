package com.kennyb1201.kbstream.ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remote BingeCat history badges Library rows (spec 2026-11-28).
 *
 * The refresh has always built BingeCat's remote watched set - it is what the
 * snapshot persists in its `H` lines - and nothing ever drew a badge from it:
 * a title played on another device showed a checkmark on Home's tracker cards
 * and none in Library. The keys already line up exactly (`BingeCatRow.watchedKey`
 * and `LibraryItem.watchedKeyCandidates` are the same two spellings in the same
 * order), so this is a merge, not a translation - which is why it is pinned as
 * wiring: the set has to reach `resolve()`, it has to be filed as `watched`
 * rather than as a side variable, and it has to stay behind the ownership rule
 * the local badges already take.
 */
class BingeCatRemoteWatchedBadgeContractTest {

    private val viewModel by lazy { source(VIEW_MODEL) }
    private val enrich by lazy { functionBody("private fun enrich(") }

    // ── F1: the merge, in the one place it can work ────────────────────────

    @Test
    fun `a remote watched title is filed as the row's own watched key`() {
        val merge = enrich.substringAfter("if (watched == null) {")
            .substringBefore("// The eye:")
        assertTrue(
            "the row's own candidate spellings are what BingeCat's keys match: " +
                "a translated key would be a second vocabulary to keep in step",
            merge.contains("item.watchedKeyCandidates()") &&
                merge.contains(".firstOrNull { key -> key in bingeCatWatched }")
        )
        assertTrue(
            "filed as `watched`, so the existing publish loop and the existing " +
                "per-row replace handle it with no second path",
            merge.contains("?.let { key -> watched = key }")
        )
    }

    @Test
    fun `the merge sits after the local checks and before the ownership gate`() {
        val localImdb = enrich.indexOf("isWatchedCached(imdbId, normalizedType)")
        val localTmdb = enrich.indexOf("isWatchedCached(tmdbWatchedId, normalizedType)")
        val remote = enrich.indexOf("key in bingeCatWatched")
        val eye = enrich.indexOf("var partiallyWatched")
        val gate = enrich.indexOf("titleOwnedByAnotherProfile(")
        assertTrue("the local IMDB check is missing", localImdb >= 0)
        assertTrue("the local tmdb: check is missing", localTmdb >= 0)
        assertTrue("the remote merge is missing", remote >= 0)
        assertTrue(
            "a local answer must win, so the remote set is only consulted when " +
                "both local checks left nothing: $remote !in ($localTmdb, $eye)",
            remote > localTmdb && remote < eye
        )
        assertTrue(
            "and the remote key has to reach the gate with the local ones, " +
                "or it would badge a title another profile owns",
            gate > remote
        )
        assertTrue(
            "the eye is a claim about this profile only - a remote title-level " +
                "match must never set it",
            !enrich.substring(remote, eye).contains("partiallyWatched")
        )
    }

    @Test
    fun `the badge pass adds no BingeCat read of its own`() {
        // The set arrives as a parameter: the snapshot behind it was already
        // read by the refresh (30-minute cache) or is already on disk. A call
        // from in here would be a second history request per Library build,
        // which is the one thing the spec forbids.
        assertTrue(
            "enrich takes the set",
            viewModel.contains(
                "bingeCatWatched: Set<String> = emptySet()"
            )
        )
        assertFalse(
            "and does not reach BingeCat itself: ${enrich.take(200)}",
            enrich.contains("bingecatRepository.") ||
                enrich.contains("BingeCatRepository") ||
                enrich.contains("watchedHistorySnapshot")
        )
    }

    // ── F2: both call sites supply it from a read already made ─────────────

    @Test
    fun `the refresh hands over the snapshot it already read`() {
        val call = viewModel.substringAfter("enrich(")
            .substringBefore("bingeCatWatched = bingecatSnapshot")
        assertTrue(
            "the refresh path has to pass the snapshot's own watched set",
            viewModel.contains("bingeCatWatched = bingecatSnapshot?.watched.orEmpty()")
        )
        // Not a new fetch: the snapshot variable in that scope is the result of
        // the repository call the refresh already makes.
        assertTrue(
            "the set must come from the snapshot, not a fresh read",
            call.isNotBlank() &&
                viewModel.contains("val bingecatSnapshot = if (bingecatReady) {")
        )
    }

    @Test
    fun `an open BingeCat list badges from the cached snapshot only`() {
        assertTrue(
            "the list-open path must not depend on a refresh having run: it " +
                "reads memory, else disk, never the network",
            viewModel.contains(
                "bingeCatWatched = bingecatRepository.cachedSnapshot()?.watched.orEmpty()"
            )
        )
    }

    // ── the ceiling, stated where the read lives ───────────────────────────

    @Test
    fun `the one-page read is documented as the ceiling rather than widened`() {
        val repository = source(BINGECAT_REPOSITORY)
        assertTrue(
            "a badge hint, not a history mirror: the 100-row page stays as it is",
            repository.contains("PAGE_SIZE = 100") &&
                repository.contains("val watched = readWatched(mapped)")
        )
        assertFalse(
            "folding the paged walk into this set is the follow-up, not this spec",
            viewModel.contains("bingeCatWatched = bingecatRepository.watchedHistorySnapshot")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun functionBody(signature: String): String {
        val start = viewModel.indexOf(signature)
        assertTrue("source missing function: $signature", start >= 0)
        val brace = viewModel.indexOf('{', start)
        assertTrue("no body for function: $signature", brace >= 0)
        val rest = viewModel.substring(brace + 1)
        val end = Regex("\\n {4}\\S").find(rest)?.range?.first ?: rest.length
        return rest.substring(0, end)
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
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/library/LibraryViewModel.kt"
        const val BINGECAT_REPOSITORY =
            "com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt"
    }
}
