package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BingeCat joins Detail's watched union (spec 2026-11-29, audit G9 F1).
 *
 * The union was local + Simkl + MDBList + Trakt, and BingeCat was write-only on
 * this screen: an episode watched only on BingeCat drew no tick on the season
 * chips or the episode cards, while the same episode watched on any of the
 * other three did. The tracker-independence principle makes that a gap, not a
 * choice - a BingeCat-only viewer saw an untouched show on Detail.
 *
 * What is pinned is the wiring the other three legs already have: a field read
 * once and kept for local-only rebuilds, the answered-read-moves-it rule, both
 * read doors (the cold load's fan-out and the bounded revisit refresh), and
 * every place a tracker slice has to be cleared or subtracted so another
 * title's pairs cannot leak onto this page.
 */
class DetailBingeCatWatchedUnionContractTest {

    private val viewModel by lazy { source(VIEW_MODEL) }

    @Test
    fun `BingeCat is a member of the merged watched keys`() {
        val publish = functionBody("private fun publishWatchedEpisodeKeys(")

        assertTrue(
            "the union has a BingeCat term, in the same key spelling the other " +
                "legs use",
            publish.contains(
                "bingecatWatchedEpisodes.map { (season, episode) -> " +
                    "\"\$parentId:\$season:\$episode\" }"
            )
        )
        val traktAt = publish.indexOf("traktWatchedEpisodes.map {")
        val bingecatAt = publish.indexOf("bingecatWatchedEpisodes.map {")
        assertTrue("the BingeCat term is missing", bingecatAt >= 0)
        assertTrue(
            "it is unioned after the sets it joins, so the build is one " +
                "expression and not a later patch-up",
            traktAt in 0 until bingecatAt
        )
    }

    @Test
    fun `the leg is read once, kept, and only an answered read moves it`() {
        assertTrue(
            "the field is held like the MDBList and Trakt sets, so a local-only " +
                "rebuild costs no second history walk",
            viewModel.contains("private var bingecatWatchedEpisodes: Set<Pair<Int, Int>> = emptySet()")
        )
        assertTrue(
            "and it remembers which show it belongs to",
            viewModel.contains("private var bingecatKeysReadFor: String? = null")
        )

        val apply = functionBody("private fun applyBingeCatLeg(")
        assertTrue(
            "an answered read replaces the set and stamps the show",
            apply.contains("bingecatWatchedEpisodes = episodes") &&
                apply.contains("bingecatKeysReadFor = parentId")
        )
        // Anchored on the write rather than on the text before the first log
        // call: since spec 2026-12-14 (F2) a stale leg logs and returns before
        // the write, so "everything up to the first log" is no longer the
        // guard - the guard is the one surrounding the two assignments.
        assertTrue(
            "a read that did not answer keeps both - the rule the other legs " +
                "were fixed to",
            apply.contains(
                "if (episodes != null) {\n            bingecatWatchedEpisodes = episodes\n" +
                    "            bingecatKeysReadFor = parentId"
            )
        )
        assertTrue(
            "and the leg reports itself in the diagnostics line - now with how " +
                "the set was obtained, so a replayed or salvaged set is not read " +
                "as a live answer",
            apply.contains("logWatchedLeg(") &&
                apply.contains("\"bingecat\",") &&
                apply.contains("origin = if (episodes != null) bingecatAnswerOrigin else null")
        )
    }

    @Test
    fun `both tracker read doors carry the leg`() {
        val coldLoad = functionBody("    fun load(\n        type: String,")
        val refresh = functionBody("private suspend fun refreshTrackerEpisodeSets(")

        listOf("the cold load" to coldLoad, "the revisit refresh" to refresh).forEach {
            (name, body) ->
            assertTrue(
                "$name is missing the BingeCat read launch",
                body.contains("readBingeCatWatchedEpisodes(")
            )
            assertTrue(
                "$name must apply the answer through the shared rule",
                body.contains("applyBingeCatLeg(")
            )
        }

        assertTrue(
            "and the read is gated on BingeCat being ready, so an unconfigured " +
                "install (or one without history:read) makes no request at all",
            viewModel.contains("bingecatRepository.isReady()")
        )

        val read = functionBody("private suspend fun readBingeCatWatchedEpisodes(")
        assertTrue(
            "the read is the WALKED timeline, not the one-page badge hint: a " +
                "tick that is only true for the last ~100 rows is not a history",
            read.contains("bingecatRepository.watchedHistorySnapshot()")
        )
        assertTrue(
            "and it is folded by the show keys the snapshot canonicalises",
            read.contains("val ids = localHistoryParentIds(parentId)") &&
                read.contains("snapshot.watchedEpisodesFor(ids)")
        )
        assertTrue(
            "a null snapshot is the leg's no-answer, not an empty set - since " +
                "2026-12-02 it has already asked the pages an unfinished walk " +
                "landed, it then asks the per-title fallback, and only then " +
                "answers null",
            read.contains("if (snapshot == null)") &&
                read.contains("val held = runCatching { fallback.load(parentId) }.getOrNull()") &&
                read.contains("return held") &&
                read.contains("bingecatRepository.watchedHistoryPartial()")
        )
    }

    @Test
    fun `another title's pairs cannot survive onto this page`() {
        val adopt = functionBody("private fun adoptTrackerSetsFor(")
        assertTrue(
            "adopting a new show clears the set with the other tracker slices",
            adopt.contains("bingecatWatchedEpisodes = emptySet()")
        )

        val forget = functionBody("private fun forgetTrackerPairs(")
        assertTrue(
            "and an un-watch subtracts from it, or the next rebuild unions the " +
                "episode straight back",
            forget.contains("bingecatWatchedEpisodes = bingecatWatchedEpisodes - pairs")
        )
    }

    @Test
    fun `a BingeCat-only title opens on the tab its history asks for`() {
        val presence = functionBody("private fun publishHistoryPresence(")
        assertTrue(
            "the presence answer counts the BingeCat set: a show watched only " +
                "there has history, and must open on Episodes",
            presence.contains("bingecatWatchedEpisodes.isNotEmpty()")
        )
    }

    @Test
    fun `the leg is one of the legs completeness is measured by`() {
        // This pinned the OPPOSITE until 2026-12-02: the leg was kept out of the
        // completeness check because its read is a paged walk, on the reasoning
        // that a late answer only adds keys. The field paste showed what that
        // costs: `watched: ... bingecat=no-answer | local=0 keys=8 swap=yes
        // all-legs=yes`. The leg that carries this viewer's own marks answered
        // nothing, the merge called itself complete, and the set on screen was
        // SWAPPED for one without its ticks - the trim the hold rule exists to
        // prevent.
        //
        // Including it cannot hold a first paint: both read doors await the leg
        // before their publish (the cold load's fan-out, and the revisit
        // refresh, which republishes after its reads). It only stops a COMPLETE
        // set being replaced by a leg-poor one.
        val complete = functionBody("private fun trackerLegsComplete(")

        assertTrue(
            "the fourth leg's answer decides completeness with the other three",
            complete.contains("bingecatKeysReadFor != parentId")
        )
        assertTrue(
            "and it is only demanded of an install that has the leg at all",
            complete.contains("bingecatRepository.isReady()")
        )
        assertTrue(
            "a leg that was deliberately not launched for the title (a movie) " +
                "has nothing to say, so it stamps the marker instead of holding " +
                "the page incomplete forever",
            viewModel.contains("bingecatKeysReadFor = id")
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
        assertEquals("unbalanced body for: $signature", 0, depth)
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
