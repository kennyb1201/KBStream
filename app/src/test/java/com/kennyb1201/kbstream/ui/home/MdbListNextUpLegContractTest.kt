package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MDBList next-episode leg's wiring (Slice A extension, X1/X4).
 *
 * What a pure test cannot see is that the leg is reached at all, that it is
 * fed by the cached snapshot rather than a new request, that it resolves
 * through the SAME builder as the Trakt and BingeCat legs (no second card
 * shape), and that the slot arrives once with both halves - the parts a
 * compile cannot check and a device proves only with an account.
 *
 * The behaviour itself is the settlers' job: an MDBList-only profile with no
 * local history is the case that was impossible before this leg.
 */
class MdbListNextUpLegContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun count(haystack: String, needle: String): Int {
        var index = haystack.indexOf(needle)
        var found = 0
        while (index >= 0) {
            found++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return found
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val HOME_UP_NEXT = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
        const val ARRIVALS = "com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt"
        const val MDBLIST_WATCHED = "com/kennyb1201/kbstream/data/mdblist/MdbListWatched.kt"
    }

    private fun loader(): String {
        val model = source(VIEW_MODEL)
        assertTrue(
            "the leg exists, or this slice is not the slice",
            model.contains("private suspend fun loadMdbListNextEpisodeUpNextItems(")
        )
        return model
            .substringAfter("private suspend fun loadMdbListNextEpisodeUpNextItems(")
            .substringBefore("    /**\n     * Builds one Continue Watching card from a paused MDBList session.")
    }

    // ── the gates and the read ────────────────────────────────────────────

    @Test
    fun `no key answers NotConfigured before any read`() {
        val leg = loader()
        val gate = leg.indexOf("if (!MdbListClient.isConfigured(appContext)) {")
        val read = leg.indexOf("watchedSnapshotOrNull")
        assertTrue("the paused loader's own guard", gate >= 0)
        assertTrue(
            "a keyless device must not even ask, and must not read the snapshot",
            read > gate && leg.contains("return@withProfile MdbListNextUpResult.NotConfigured")
        )
    }

    @Test
    fun `the snapshot is the cached read, and one index is built per cycle`() {
        val leg = loader()
        assertTrue(
            "A5: the cached answer-or-null snapshot, not a new endpoint, and a " +
                "parked null is Failed",
            leg.contains("runCatchingCancellable { MdbListClient.watchedSnapshotOrNull(appContext) }") &&
                leg.contains("MDBList watched snapshot did not answer")
        )
        assertEquals(
            "ONE index per cycle, built for this leg: a per-show prefix scan is " +
                "fine once and pathological per poster",
            1,
            count(leg, "mdbListNextEpisodeShowIndex(")
        )
        assertTrue(
            "and the per-row build takes its episodes from that index",
            leg.contains("watchedEpisodes = byShow.getValue(showKey)")
        )
    }

    @Test
    fun `the leg enumerates series only, in snapshot order, uncapped and bounded`() {
        val leg = loader()
        assertFalse(
            "a film has no next episode; movies stay with the paused leg",
            leg.contains("movieKeys")
        )
        assertFalse(
            "the alphabetical order is gone (spec 2026-11-29, G7): sorting raw key " +
                "strings put every tmdb: form before every tt… one and excluded " +
                "shows for their id, not their age",
            leg.contains(".sorted()")
        )
        assertTrue(
            "and the leg takes the tracker's own index order instead, like Trakt " +
                "and BingeCat",
            leg.contains("val showKeys = byShow.keys.toList()")
        )
        assertFalse(
            "and NO count cap (spec 2026-11-29): every show with watched " +
                "episodes is enumerated - a show the viewer finished months ago " +
                "must not be trimmed off the rail by a slot",
            leg.contains(".take(")
        )
        assertTrue(
            "the paused leg's concurrency bound is still there: it bounds " +
                "parallelism, not count",
            leg.contains("concurrency = MDBLIST_UP_NEXT_CONCURRENCY")
        )
    }

    @Test
    fun `the leg writes nothing and adds no gate of its own`() {
        val leg = loader()
        assertFalse(
            "a tracker read must never write: the paused builder's scrobbleClear stays on its own path",
            leg.contains("scrobbleClear")
        )
        assertFalse("no local-history gate: the snapshot is the evidence", leg.contains("hasLocalProgress"))
        assertFalse("no local reads at all on this path", leg.contains("historyDao"))
    }

    // ── one card shape, shared with the other tracker legs ────────────────

    @Test
    fun `the leg resolves through the shared tracker builder`() {
        val leg = loader()
        assertTrue(
            "the Trakt/BingeCat builder, verbatim - no second card shape for this leg",
            leg.contains("buildTrackerNextEpisodeUpNextItem(")
        )
        assertTrue(
            "its own id prefix, so it can never collide with a paused card's id",
            leg.contains("idPrefix = \"mdblist:next:\"")
        )
        assertTrue(
            "its own resume source, which is also what seeds the slot it belongs to",
            leg.contains("resumeSource = ResumeSource.MDBLIST")
        )
        assertTrue("and its own diagnostic source", leg.contains("diagSource = \"mdblist\""))
        val model = source(VIEW_MODEL)
        assertFalse(
            "there is no bespoke MDBList next-episode builder to drift from the shared one",
            model.contains("buildMdbListNextEpisodeUpNextItem")
        )
    }

    @Test
    fun `one unbuildable show drops that row only`() {
        val leg = loader()
        assertTrue(
            "the per-row batch builder keeps the other shows when one build fails",
            leg.contains("buildInRecencyBatches(") &&
                leg.contains("build = { showKey ->") &&
                leg.contains("dedupeTrackerNextEpisodeCards(built)")
        )
    }

    @Test
    fun `the dual-form twins are collapsed inside the leg`() {
        val leg = loader()
        assertTrue(
            "the funnel is a backstop, not the plan",
            leg.contains("dedupeTrackerNextEpisodeCards(built)")
        )
        val upNext = source(HOME_UP_NEXT)
        val dedupe = upNext
            .substringAfter("internal fun dedupeTrackerNextEpisodeCards(")
            .substringBefore("/** True when this card's parent id is the IMDb form")
        assertTrue(
            "IMDb-first, and deterministically - not whichever twin the funnel picked",
            dedupe.contains("!existing.isImdbFormCard() && card.isImdbFormCard() -> card")
        )
        assertTrue(
            "unpaired cards are kept, never guessed into a show",
            dedupe.contains("if (tmdbId <= 0) {") && dedupe.contains("unpaired += card")
        )
    }

    // ── tri-state and the single arrive ───────────────────────────────────

    @Test
    fun `the leg maps its three answers like Trakt's`() {
        val leg = loader()
        assertTrue("success carries the cards", leg.contains("MdbListNextUpResult.Success(items)"))
        assertTrue(
            "a throw is Failed, after the cancellation rethrow",
            leg.contains("throw e") &&
                leg.contains("MdbListNextUpResult.Failed(e)")
        )
        assertTrue(
            "and the leg has its own log line, distinct from the paused leg's",
            leg.contains("\"MDBList next-up load succeeded: \"") &&
                source(VIEW_MODEL).contains("\"MDBList load succeeded: raw=")
        )
    }

    @Test
    fun `one launch, one arrive, and a failure preserves the whole slot`() {
        val model = source(VIEW_MODEL)
        val block = model
            .substringAfter("// MDBList arrives ONCE for its whole slot")
            .substringBefore("} catch (e: kotlinx.coroutines.CancellationException)")

        assertTrue(
            "both halves are read in the one launch, paused first as the slot's own answer",
            block.contains("val paused =") && block.contains("loadMdbListUpNextItems(passProfileId)")
        )
        assertTrue(
            "Success arrives them together",
            block.contains("arrivals.arrive(") && block.contains("paused + next.items")
        )
        assertTrue(
            "no key clears the slot (the paused half is empty without one)",
            block.contains("MdbListNextUpResult.NotConfigured ->") &&
                // Five mentions now: the partial-next update and the two
                // failures that NAME the slot in a noteNotAnswered.
                count(block, "TrackerFeed.MDBLIST") == 5 &&
                count(block, "arrivals.arrive(") == 2 &&
                count(block, "arrivals.arrivePartial(") == 1 &&
                count(block, "arrivals.noteNotAnswered(") == 2
        )
        val failed = block.substringAfter("is MdbListNextUpResult.Failed ->")
        assertTrue(
            "a failed read does NOT arrive: no answer is not an empty answer",
            failed.contains("preserving existing Up Next data")
        )
        assertFalse(
            "and it must not hand the slot an empty list",
            failed.contains("arrivals.arrive(")
        )
    }

    @Test
    fun `a previous MDBList card seeds its own slot`() {
        val arrivals = source(ARRIVALS)
        assertTrue(
            "MDBLIST cards seed the MDBLIST slot, which is what lets a Failed path preserve them",
            arrivals.contains("ResumeSource.MDBLIST -> TrackerFeed.MDBLIST")
        )
        assertTrue(
            "and the merge order is untouched by this slice",
            arrivals.contains("MERGE_ORDER")
        )
    }

    // ── spec 2026-11-29 (G7): index order and dedupe before the build ────

    @Test
    fun `the leg builds one candidate per show, through the snapshot's aliases`() {
        val leg = loader()

        assertTrue(
            "the index is built from the snapshot's own alias map, so a dual-form " +
                "show is one row before anything is built",
            leg.contains("aliases = snapshot.showIdAliases")
        )
        assertTrue(
            "and the downstream dedupe stays: the backstop for a pairing this " +
                "snapshot does not know (old disk rows parse with an empty map)",
            leg.contains("dedupeTrackerNextEpisodeCards(built)")
        )
        assertTrue(
            "the build reads the collapsed index, not the raw per-form one, so a " +
                "dual-form show is built from the union of both forms' episodes",
            leg.contains("val byShow =\n                mdbListNextEpisodeShowIndex(")
        )
        assertTrue(
            "and the index helper lives with the snapshot helpers it needs",
            source(MDBLIST_WATCHED)
                .contains("internal fun mdbListNextEpisodeShowIndex(")
        )
    }

    // ── spec 2026-11-29 (G6): a failed paused half preserves the slot ────

    @Test
    fun `a failed paused read preserves the slot instead of emptying it`() {
        val model = source(VIEW_MODEL)
        val paused =
            model
                .substringAfter("private suspend fun loadMdbListUpNextItems(")
                .substringBefore("    /**")

        assertTrue(
            "the fetch throws through to the leg's own catch",
            paused.contains("val sessions = MdbListClient.getPlaybackSessions(appContext)") &&
                !paused.contains("getOrDefault(emptyList())")
        )
        assertTrue(
            "which is Failed now, not an empty list the fan-out would arrive",
            paused.contains("MdbListPausedUpNextResult.Failed(e)")
        )
        assertTrue(
            "and an answer, even an empty one, is still Success",
            paused.contains("MdbListPausedUpNextResult.Success(items)") &&
                paused.contains("MdbListPausedUpNextResult.NotConfigured")
        )
        assertTrue(
            "one session that cannot be resolved still drops only its own row",
            paused.contains("runCatchingCancellable {") &&
                paused.contains(".getOrNull()")
        )
        assertTrue(
            "the result type exists beside the next-episode one",
            source(HOME_UP_NEXT)
                .contains("internal sealed interface MdbListPausedUpNextResult")
        )

        val block =
            model
                .substringAfter("// MDBList arrives ONCE for its whole slot")
                .substringBefore("} catch (e: kotlinx.coroutines.CancellationException)")
        assertTrue(
            "the launch preserves the whole slot on a failed paused half",
            block.contains("is MdbListPausedUpNextResult.Failed ->") &&
                block.contains("MDBLIST paused next-up failed") &&
                block.contains("preserving existing Up Next data") &&
                block.contains("if (paused == null) return@launch")
        )
        val failedPaused =
            block
                .substringAfter("is MdbListPausedUpNextResult.Failed ->")
                .substringBefore("MdbListPausedUpNextResult.NotConfigured ->")
        assertFalse(
            "and no arrive on that arm: no answer is not an empty answer",
            failedPaused.contains("arrivals.arrive(")
        )
    }

    // ── the paused leg is only re-arrived, never changed ──────────────────

    @Test
    fun `the paused builder keeps its gate and its cleanup`() {
        val model = source(VIEW_MODEL)
        val paused = model
            .substringAfter("private suspend fun buildMdbListUpNextItem(")
            .substringBefore("    /**\n     * Trakt's paused sessions.")
        assertTrue(
            "its completed-movie gate stays",
            paused.contains("if (localCompletedMovie || snapshotWatchedMovie || cachedWatchedMovie) {")
        )
        assertTrue("and its stale-session cleanup stays", paused.contains("MdbListClient.scrobbleClear"))
        assertFalse(
            "the stale claim about the shared watched state is gone: the union now includes MDBList",
            paused.contains("MDBList's watched history is deliberately not in it")
        )
        assertTrue(
            "and it says so",
            paused.contains("union of local rows, Simkl, Trakt and MDBList")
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
}
