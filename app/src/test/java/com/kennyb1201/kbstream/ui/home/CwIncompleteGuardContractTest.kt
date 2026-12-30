package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching counts must go ABSENT on a cold watched state, never wrong
 * (spec 2026-12-01, commissioned from Kenny's 2026-11-30 field report).
 *
 * The field: Simpsons read "0 of 810" and Universal Basic Guys "0 of 40" while
 * the same cards' "N ep. left" chips were right, and shows with no resume row at
 * all (Bradley Walsh, House, Joey) simply had no counts. The counts re-formed
 * within minutes of every force-stop until the tracker quota reset, so it was
 * never a fossil: each rebuild re-derived it.
 *
 * The mechanism is one ordering. `resolveSeriesTargetFromSharedWatchedState` has
 * six exits and exactly one - the resume branch - sat ABOVE the
 * `watchedStateIsIncomplete` guard, so a cold state (the preload could not read
 * a tracker leg, so the maps were empty) was counted from those empty maps and
 * returned as a confident `(0, total)`. A show with no resume row never reached
 * a count at all and answered nulls by accident.
 *
 * The fix is fail-soft in three parts, and these pins are ordered the same way:
 *
 *  1. the guard runs FIRST, so every return below it is reached only with a
 *     state complete enough to count - a non-null target, null counts, and
 *     [ResolvedHomeSeriesTarget.countsUnknown] set;
 *  2. the row build withholds its OWN local fallbacks for such a target: a
 *     whole-show completion count paired with one season's stored total would
 *     print a clamped lie ("22 of 22") where the wrong zero used to be. Cached
 *     totals stay trusted - under this code the cache is complete-derived;
 *  3. the preload keeps the LOCAL rows on a cold leg (they are real evidence)
 *     while recording which legs were cold, so the partial state is never
 *     "loaded" and the show is retried until the state warms.
 *
 * Pinned by reading the sources: the resolver, the rail pass and the preload are
 * all methods of one 19k-line ViewModel over Room, TMDB and three trackers, so a
 * JVM test cannot call them. The ordering pin below is the one that fails
 * against the pre-fix tree; the rest pin the shape that keeps the class closed.
 */
class CwIncompleteGuardContractTest {

    private val viewModel by lazy { source("ui/home/HomeViewModel.kt") }
    private val model by lazy { source("ui/home/HomeUpNext.kt") }

    /** The resolver, whole. */
    private val resolver by lazy {
        slice(
            viewModel,
            "private suspend fun resolveSeriesTargetFromSharedWatchedState(",
            "\nprivate suspend fun calculateEpisodesRemaining("
        )
    }

    /** Just the incomplete-state guard's return. */
    private val guard by lazy {
        slice(resolver, "if (watchedStateIsIncomplete) {", "/*\n     * First preference:")
    }

    /** The Continue Watching build's row pass, where the card's counts are set. */
    private val pass by lazy {
        slice(viewModel, "private fun observeUpNext()", "private suspend fun dropSupersededResumeRows(")
    }

    /** The preload, from its signature to the next member. */
    private val preload by lazy {
        slice(viewModel, "private suspend fun preloadWatchedEpisodeStateForShow(", "\n    private")
    }

    private val clear by lazy {
        slice(viewModel, "private suspend fun clearWatchedStateCaches(", "\n    /**\n")
    }

    // ── F1a: the ordering is the defect ────────────────────────────────────

    @Test
    fun `the incomplete guard runs before the resume branch`() {
        val guardAt = resolver.indexOf("if (watchedStateIsIncomplete) {")
        val resumeAt = resolver.indexOf("val resume =\n        try {")

        assertTrue("the incomplete-state guard is missing from the resolver", guardAt >= 0)
        assertTrue("the resume branch is missing from the resolver", resumeAt >= 0)
        assertTrue(
            "the guard must run BEFORE the resume branch: below it, a cold watched state " +
                "reaches the resume return and is printed as a confident (0, total) - the " +
                "Simpsons \"0 of 810\"",
            guardAt < resumeAt
        )
        assertTrue(
            "and the pair it answers with is computed above it, from the counts loop alone",
            resolver.indexOf("val knownSeason =") in 0 until guardAt
        )
        assertTrue(
            "nothing in the guard reads the resume row: the pair is the tracker's own or " +
                "the furthest watched episode",
            !guard.contains("resume")
        )
    }

    // ── F1a: the guard's shape ─────────────────────────────────────────────

    @Test
    fun `the guard answers a non-null target with no counts`() {
        assertTrue(
            "null is not neutral here - buildLocalNextUpItem reads it as \"finished\" and " +
                "drops the card",
            guard.contains("return ResolvedHomeSeriesTarget(")
        )
        assertFalse("the guard must never answer null", guard.contains("return null"))
        assertTrue("the known pair is kept", guard.contains("season = knownSeason,"))
        assertTrue("the known pair is kept", guard.contains("episode = knownEpisode,"))
        assertTrue(
            "and the counts are absent, not zero",
            guard.contains("episodesWatched = null,") &&
                guard.contains("episodesTotal = null,") &&
                guard.contains("episodesRemaining = null,")
        )
        assertTrue(
            "flagged, so the row build withholds its own fallbacks too",
            guard.contains("countsUnknown = true")
        )
    }

    @Test
    fun `countsUnknown is set by the guard and nowhere else`() {
        assertEquals(
            "only the incomplete-state guard may mark a target's counts unknown",
            1,
            viewModel.split("countsUnknown = true").size - 1
        )
        assertTrue(
            "the model carries the flag, defaulting false so every other return is trusted",
            model.contains("val countsUnknown: Boolean = false,")
        )
        assertTrue(
            "a target with null counts is not \"caught up\": the card is KEPT, not dropped",
            model.contains("val watched = episodesWatched ?: return false") &&
                model.contains("val total = episodesTotal ?: return false")
        )
    }

    // ── F1b: the row build must not backfill what the guard withheld ───────

    @Test
    fun `the row build withholds its local fallbacks on an unknown-counts target`() {
        assertTrue(
            "the gate is derived from the resolver's own verdict",
            pass.contains("val countsWithheld =") &&
                pass.contains("resolvedSeriesTarget?.countsUnknown == true &&") &&
                pass.contains("tmdbEpisodeTotals == null")
        )
        assertEquals(
            "the watched and remaining fallbacks are gated on the resolver's verdict",
            2,
            pass.split("if (countsWithheld)").size - 1
        )
        assertTrue(
            "A3: a per-season stored total never masquerades as the show total",
            !pass.contains("entry.totalEpisodesInSeason")
        )
        assertTrue(
            "so the watched count becomes nullable rather than a fabricated set size",
            pass.contains("val localWatchedCount: Int? =")
        )
        assertTrue(
            "and the card carries no count instead of a clamped one",
            pass.contains("episodesWatched = localWatchedCount?.takeIf { it > 0 },")
        )
    }

    @Test
    fun `a cold resolve can neither write nor overwrite the totals cache`() {
        assertTrue(
            "ShowEpisodeTotals exists only when BOTH counts resolved",
            pass.contains("resolved.episodesWatched?.let { watched ->") &&
                pass.contains("resolved.episodesTotal?.let { total ->") &&
                pass.contains("ShowEpisodeTotals(watched, total)")
        )
        assertTrue(
            "a cold target falls through to the cached totals, which are complete-derived",
            pass.contains("?: cachedTotals")
        )
        assertTrue(
            "and the cache write is guarded by the totals it just resolved",
            pass.contains("tmdbEpisodeTotals?.let { totals ->") &&
                pass.contains("showEpisodeTotalsCache[tmdbId] = totals")
        )
        assertTrue(
            "a card with no totals is handed to the deferred pass, not filled with a guess",
            pass.contains("if (tmdbEpisodeTotals == null) {") &&
                pass.contains("deferredTotals[tmdbId] =")
        )
    }

    // ── F2: the preload keeps the local rows, and stays re-enterable ───────

    @Test
    fun `a cold preload keeps the local rows and stays re-enterable`() {
        assertTrue(
            "coldness is recorded per leg, not as one anonymous flag",
            preload.contains("val coldTrackerLegs = mutableSetOf<String>()")
        )
        listOf("s", "m", "t").forEach { prefix ->
            assertTrue(
                "$prefix records its cold leg by name, so a leg that answers later can be " +
                    "cleared without discarding the others",
                preload.contains("$prefix.third?.let { coldTrackerLegs += it }")
            )
        }
        assertTrue(
            "the cold path is the named-leg branch",
            preload.contains("if (coldTrackerLegs.isNotEmpty()) {")
        )
        assertTrue(
            "the local rows are kept: a partial state is written, never an empty one",
            preload.contains("if (hasEvidence) {") &&
                preload.contains("trackerCompletedEpisodes.isNotEmpty()") &&
                preload.contains("mergedWatchedKeys.isNotEmpty()")
        )
        assertTrue(
            "the show is still marked incomplete, so no count is computed from the partial state",
            preload.contains("watchedStateIncompleteShows.add(parentId)")
        )
        assertTrue(
            "and the cold legs are recorded so the show is never treated as loaded",
            preload.contains("watchedStateColdTrackerLegs[parentId] =") &&
                preload.contains("watchedStateColdTrackerLegs[parentId]\n                                .isNullOrEmpty()")
        )
        assertTrue(
            "a pass whose legs all answered clears the record",
            preload.contains("watchedStateColdTrackerLegs.remove(parentId)")
        )
        assertTrue(
            "the record is written on the cold path, before the ordinary write block",
            preload.indexOf("watchedStateColdTrackerLegs[parentId] =") in
                0 until preload.indexOf("watchedStateColdTrackerLegs.remove(parentId)")
        )
    }

    @Test
    fun `the cold-leg record dies with the maps it describes`() {
        assertTrue(
            "the record is cleared with the maps it qualifies",
            clear.contains("watchedStateColdTrackerLegs.clear()")
        )
        assertTrue(
            "which are still cleared by the same function",
            clear.contains("watchedStateIncompleteShows.clear()") &&
                clear.contains("trackerWatchedEpisodesByShow.clear()") &&
                clear.contains("watchedEpisodeKeysByShow.clear()")
        )
    }

    // ── harness ────────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val base = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                val candidate = File(base, relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private fun slice(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        require(start >= 0) { "$startMarker is missing" }
        val end = source.indexOf(endMarker, start + startMarker.length)
        require(end > start) { "$endMarker must follow $startMarker" }
        return source.substring(start, end)
    }
}
