package com.kennyb1201.kbstream.ui.library

import java.io.File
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

    // ── G9 F2: the checkmark is now a claim the evidence has to support ────

    @Test
    fun `a partial remote series takes the eye, a finished one the checkmark`() {
        val merge = enrich.substringAfter("if (watched == null) {")
            .substringBefore("// The eye:")

        assertTrue(
            "the walked timeline is asked for this row's own show keys",
            merge.contains("bingeCatEpisodes") &&
                merge.contains(".watchedEpisodesFor(bingeCatShowKeys(item))")
        )
        assertTrue(
            "and the verdict is the shared aired-run rule, not a second opinion",
            merge.contains("bingeCatAiredRunCoverageFor(detail, watchedPairs)")
        )
        assertTrue(
            "watched-but-incomplete files the EYE, the one badge this block " +
                "could not claim before G9",
            merge.contains("if (coverage == false) {") &&
                merge.contains("remotePartial = remoteKey")
        )
        assertTrue(
            "covered (and cannot-tell) still files the checkmark exactly as " +
                "before, so no badge is taken away on missing data",
            merge.contains("remoteKey?.let { key -> watched = key }")
        )
        assertTrue(
            "the pairs can name a title on their own: a play older than the " +
                "one-page hint is not in `watched` at all",
            merge.contains("?: candidates.firstOrNull().takeIf { watchedPairs.isNotEmpty() }")
        )
        assertTrue(
            "the eye keeps the row's own key spelling, like the checkmark",
            enrich.contains("if (partiallyWatched == null && watched == null) {") &&
                enrich.contains("partiallyWatched = remotePartial")
        )
    }

    @Test
    fun `the walked snapshot is what turns an eye on, so a movie is untouched`() {
        assertTrue(
            "the verdict only runs for series: a watched movie keeps its checkmark",
            enrich.contains("remoteKey != null && normalizedType == \"series\"")
        )
        assertTrue(
            "and the record it needs is read before the badge cascade, off the " +
                "same cached fetch the rating already used",
            enrich.indexOf("tmdbRepository.fetchEnrichedMetaCached(") <
                enrich.indexOf("bingeCatAiredRunCoverageFor(")
        )
    }

    @Test
    fun `the merge sits after the local checks and before the eye cascade`() {
        val localImdb = enrich.indexOf("isWatchedCached(imdbId, normalizedType)")
        val localTmdb = enrich.indexOf("isWatchedCached(tmdbWatchedId, normalizedType)")
        val remote = enrich.indexOf("key in bingeCatWatched")
        val eye = enrich.indexOf("var partiallyWatched")
        assertTrue("the local IMDB check is missing", localImdb >= 0)
        assertTrue("the local tmdb: check is missing", localTmdb >= 0)
        assertTrue("the remote merge is missing", remote >= 0)
        assertTrue(
            "a local answer must win, so the remote set is only consulted when " +
                "both local checks left nothing: $remote !in ($localTmdb, $eye)",
            remote > localTmdb && remote < eye
        )
        assertTrue(
            "and there is no ownership gate for the remote key to cross any more " +
                "(spec 2026-12-01): the BingeCat mapping is resolved from the " +
                "ACTIVE profile, so this row can only carry this profile's viewing",
            enrich.indexOf("titleOwnedByAnotherProfile(") < 0
        )
        assertTrue(
            "G9 replaces the old absolute: a remote title CAN now take the eye, " +
                "but only the partial-coverage branch decides it, and it is " +
                "filed through the same single eye variable as a local one",
            enrich.substring(remote, eye).contains("remotePartial = remoteKey") &&
                !enrich.substring(remote, eye).contains("partiallyWatched = ")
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
        assertTrue(
            "and the walked snapshot too (G9 F2) - also as a parameter, for the " +
                "same reason",
            viewModel.contains(
                "bingeCatEpisodes: BingeCatWatchedSnapshot? = null"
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
            viewModel.contains("bingeCatWatched = heldBingeCatHint(bingecatSnapshot?.watched)")
        )
        assertTrue(
            "and a failed read holds the last ANSWERED hint, or the per-row " +
                "replace would wipe a remote badge on a network blip (G9)",
            viewModel.contains("private var bingeCatWatchedHint: Set<String> = emptySet()") &&
                viewModel.contains("private fun heldBingeCatHint(read: Set<String>?): Set<String>") &&
                viewModel.contains("if (read != null) bingeCatWatchedHint = read")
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
    fun `an open BingeCat list paints from the hint, then walks in the background`() {
        // 2026-11-28 asked for the cache-only hint on open, and G9 keeps it: the
        // pane must not wait on a paged walk. What G9 adds is the walk BEHIND the
        // paint, because the hint is one page - a title last played months ago is
        // not in it, and that was the list-open gap.
        assertTrue(
            "the first paint still reads memory, else disk, never the network",
            viewModel.contains(
                "bingeCatWatched = heldBingeCatHint(bingecatRepository.cachedSnapshot()?.watched)"
            )
        )

        val open = viewModel.substringAfter("private fun loadListItems(")
            .substringBefore("private suspend fun fetchListItems(")
        assertTrue(
            "and the walked timeline is read behind the rows that just painted",
            open.contains("loadBingeCatBadges(items, version)")
        )

        val walk = viewModel.substringAfter("private fun loadBingeCatBadges(")
            .substringBefore("private fun enrich(")
        assertTrue(
            "one walk, the other legs' full-history read, not a widened hint",
            walk.contains("bingecatRepository.watchedHistorySnapshot()")
        )
        assertTrue(
            "its answer re-enriches the batch, so the badge arrives without " +
                "another open",
            walk.contains("bingeCatEpisodes = snapshot") &&
                walk.contains("enrich(rows, v, bingeCatWatched = hint, bingeCatEpisodes = snapshot)")
        )
        assertTrue(
            "a failed or truncated walk changes nothing, so no badge is " +
                "taken away by a read that did not answer",
            walk.contains("if (snapshot == null) return@launch")
        )
        assertTrue(
            "and a pane opened while the walk is in flight queues instead of " +
                "paying for a second history read",
            walk.contains("bingeCatEpisodesJob?.isActive == true") &&
                walk.contains("pendingBingeCatBadgeBatches += items to version")
        )
    }

    @Test
    fun `the ALL pass gets the same walk, so the eye is not list-open-only`() {
        val refresh = viewModel.substringAfter("\n    fun refresh() {")
            .substringBefore("private fun loadListItems(")
        assertTrue(
            "the refresh hands over the walked snapshot it already holds",
            refresh.contains("bingeCatEpisodes = bingeCatEpisodes")
        )
        assertTrue(
            "and reads it behind the painted rows when it does not hold one",
            refresh.contains("loadBingeCatBadges(canonicalAll, version)")
        )
    }

    // ── the ceiling, stated where the read lives ───────────────────────────

    @Test
    fun `the one-page hint stays a hint, and the walk is a separate read`() {
        val repository = source(BINGECAT_REPOSITORY)
        assertTrue(
            "a badge hint, not a history mirror: the 100-row page stays as it is",
            repository.contains("PAGE_SIZE = 100") &&
                repository.contains("val watched = readWatched(mapped)")
        )
        assertFalse(
            "G9 adds the walk beside the hint rather than into it: the title " +
                "set keeps its one-page meaning and no badge reads the walk " +
                "as a key set",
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
