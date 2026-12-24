package com.kennyb1201.kbstream.ui.sports

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live poll's LEAGUE SET, pinned as wiring (audit finding 13, 2026-12-01).
 *
 * `SportsLivePollRulesTest` pins what the rules answer; this pins that the loop
 * asks them again on every wake, which is the half that was missing. The field:
 * Favorites asleep after the Lakers' 9pm final, the followed Raiders kicking off
 * at 10pm in the NFL - a league never in the set captured at arming, so it was
 * never fetched, never scored and never woke the loop; the game played out
 * unscored until a tab switch or a manual refresh.
 *
 * The ViewModel owns the Job and cannot be observed in CI (an Application, a
 * network and a clock), so the loop is read out of the source - the same reason
 * `SportsHubPollRepublishContractTest` reads the republish.
 */
class SportsHubPollLeagueSetContractTest {

    private val viewModel: String by lazy {
        flat("com/kennyb1201/kbstream/ui/sports/SportsHubViewModel.kt")
    }

    /** The armed loop's own body, from its `launch` to the next declaration. */
    private fun loop(): String {
        val start = viewModel.indexOf("livePollJob = viewModelScope.launch {")
        assertTrue("the poll is still armed through a launched Job", start >= 0)
        val end = viewModel.indexOf("private suspend fun refreshLeagues(", start)
        assertTrue("the fetch the loop calls is still declared", end > start)
        return viewModel.substring(start, end)
    }

    @Test
    fun `the loop re-derives its league set on every wake`() {
        val body = loop()
        val beat = body.indexOf("while (isActive) {")
        assertTrue("the loop still beats", beat >= 0)
        val derive = body.indexOf("SportsLivePollRules.liveLeagues(", beat)
        assertTrue(
            "the set is derived INSIDE the loop, not only once at arming - the frozen capture was the bug",
            derive > beat
        )
        val fetch = body.indexOf("refreshLeagues(", beat)
        assertTrue("and the fetch uses what the wake derived", fetch > derive)
        assertTrue(
            "with the follow set read at the same moment, never a stale capture",
            body.substring(beat, fetch).contains("_favoriteTeamKeys.value")
        )
        assertTrue(
            "the derived set is what is fetched",
            body.contains("refreshLeagues(paths, favoritesOnly || liveOnly, keys)")
        )
    }

    @Test
    fun `the wait spans the tab's whole scope, not the captured set`() {
        val body = loop()
        val waitCall = body.indexOf("delayUntilNextStartMs(")
        assertTrue("the loop still computes a re-arm wait", waitCall >= 0)
        val args = body.substring(waitCall, body.indexOf(") ?: break", waitCall))
        assertFalse(
            "the captured set is no longer what the sleep is computed over",
            args.contains("paths = paths,")
        )
        assertTrue(
            "Favorites waits over every enabled league, and a league tab over its own league",
            args.contains(
                "paths = if (favoritesOnly || liveOnly) { _sections.value.map { it.league.path } } else " +
                    // listOfNotNull, not listOf: the selected path is a String?,
                    // and no tab selected reads as no path at all.
                    "{ listOfNotNull(_selectedLeaguePath.value) }"
            )
        )
        assertTrue(
            "while the wake itself stays favorites-scoped, so a stranger's start still cannot wake it",
            args.contains("favoritesOnly = favoritesOnly,")
        )
    }

    @Test
    fun `the widened wait is a sleep, never a fetch`() {
        val body = loop()
        assertEquals(
            "one fetch call in the loop, so no league outside the live set is ever read",
            1,
            Regex("refreshLeagues\\(").findAll(body).count()
        )
        assertTrue(
            "nothing in the loop is live-or-armed for a NEW reason - the wait was the only widening",
            body.contains("if (paths.isNotEmpty() && refreshLeagues(paths, favoritesOnly || liveOnly, keys)) {") &&
                body.contains("sleepMs = SportsLivePollRules.POLL_INTERVAL_MS\n                    continue")
        )
    }

    @Test
    fun `the open sheet's league joins both live-set derivations and the beat keep-alive`() {
        val body = loop()
        val sync = viewModel
            .substringAfter("private fun syncLivePoll(")
            .substringBefore("private suspend fun refreshLeagues(")
        assertEquals(
            "arming and the per-wake re-derive both pass the open sheet's league",
            2,
            Regex("sheetLeaguePath = detailRequest\\?\\.first,").findAll(sync).count()
        )
        assertTrue(
            "the per-wake derivation is inside the loop body",
            body.contains("sheetLeaguePath = detailRequest?.first,")
        )
        val open = viewModel
            .substringAfter("fun openDetail(game: SportsGame) {")
            .substringBefore("fun closeDetail()")
        assertTrue(
            "openDetail sets detailRequest before re-aiming the tick",
            open.contains("detailRequest = game.league to game.eventId") &&
                open.indexOf("detailRequest = game.league to game.eventId") <
                open.indexOf("syncLivePoll()")
        )
        val beat = viewModel
            .substringAfter("private suspend fun refreshLeagues(")
            .substringBefore("private fun refreshDetailSummary(")
        assertTrue(
            "the still-worth-polling return keeps a live sheet league alive",
            beat.contains("val sheetLeaguePath = detailRequest?.first") &&
                beat.contains("if (path == sheetLeaguePath && SportsLivePollRules.hasLiveGame(section)) {")
        )
    }

    private fun flat(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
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
