package com.kennyb1201.kbstream.ui.home

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching offered an episode three ahead (spec 2026-11-30).
 *
 * Animal Control S5: the viewer had finished E9, the latest aired episode. The
 * resolver scanned forward from E9 and took the first episode its aired gate
 * passed: E10-E12 were dated Dec 13/20/20 (future, correctly skipped) and E13
 * carried NO air date, which `isAiredOrUnknown` answers `true` to. So the card
 * advertised E13 - three episodes ahead of where the viewer was - and its "E13
 * next" line is what made him think he had watched E12.
 *
 * Two rules fix it, and both are pinned here:
 *
 * 1. The strict rule. `isAiredOrUnknown` fails OPEN on purpose (a missing date
 *    must never hide a show from Upcoming or the hide/show decisions), so it
 *    must keep doing that. Certifying an episode as WATCHABLE is a different
 *    question and needs a different answer: only a known, parseable, strictly
 *    past date proves it. [isKnownAired] is that rule, and it is used nowhere
 *    else.
 *
 * 2. Stop at the first unwatched episode. The scan may not walk past the
 *    episode the viewer is actually on: if that one has not aired, there is no
 *    target - a later episode is never offered in its place, because episodes
 *    air in order and a later one cannot genuinely be ahead of an earlier one.
 *
 * The walk lives in `HomeViewModel` (Android-coupled, so it cannot run as a
 * plain JVM test); the pins below read that source and the Gate 2 totals loop
 * the same way the neighbouring contract tests do.
 */
class NextUpTargetAirGateTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private val viewModel by lazy { source(HOME_VIEW_MODEL) }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    // ── F1: the strict rule ──────────────────────────────────────────────

    @Test
    fun `only a strictly past date proves an episode is watchable`() {
        val airDate = "2026-12-13"

        assertTrue(
            "an episode that aired yesterday is watchable",
            isKnownAired(airDate, today = LocalDate.of(2026, 12, 14))
        )
        assertFalse(
            "today is not aired yet - TMDB dates carry no time, and the show's " +
                "day is the evening",
            isKnownAired(airDate, today = LocalDate.of(2026, 12, 13))
        )
        assertFalse(
            "a future episode is never a next-up target",
            isKnownAired(airDate, today = LocalDate.of(2026, 12, 12))
        )
    }

    @Test
    fun `every non-answer is not watchable`() {
        val today = LocalDate.of(2026, 11, 30)

        assertFalse("null (Animal Control S5E13's value)", isKnownAired(null, today))
        assertFalse("blank", isKnownAired("", today))
        assertFalse("whitespace", isKnownAired("   ", today))
        assertFalse("garbage", isKnownAired("garbage", today))
        assertFalse("an impossible date", isKnownAired("2026-13-45", today))
    }

    @Test
    fun `the epoch sentinel is an absence, not a 1970 air date`() {
        // F0 found the app's own listing hands E13 a null, so this is
        // belt-and-braces for a mirror that renders an absent date as the
        // epoch. Left unguarded it parses as a very old past date and would
        // certify the episode as aired.
        assertFalse(
            isKnownAired("1970-01-01", today = LocalDate.of(2026, 11, 30))
        )
        assertTrue(
            "a real day after the sentinel still counts",
            isKnownAired("1970-01-02", today = LocalDate.of(2026, 11, 30))
        )
    }

    @Test
    fun `isAiredOrUnknown keeps its fail-open - the Upcoming path needs it`() {
        // Regression pin, spec 2026-11-30. A later reader must not "fix" the
        // shared function by tightening it: an absent date staying aired is
        // exactly what keeps an undated show on the Upcoming rail and out of
        // the hide/show rule's way. The strict check is a second function, not
        // a change to this one.
        val rules = source(AIR_DATE_RULES)

        assertTrue(
            "AirDateRules must still declare the fail-open rule",
            rules.contains("internal fun isAiredOrUnknown(")
        )
        assertTrue("null is still aired", isAiredOrUnknown(null))
        assertTrue("blank is still aired", isAiredOrUnknown(""))
        assertTrue("unparseable is still aired", isAiredOrUnknown("garbage"))
        assertTrue(
            "a past date is still aired",
            isAiredOrUnknown("2026-11-29", today = LocalDate.of(2026, 11, 30))
        )
        assertFalse(
            "a future date is still NOT aired",
            isAiredOrUnknown("2026-12-13", today = LocalDate.of(2026, 11, 30))
        )
        assertFalse(
            "and today is still not aired",
            isAiredOrUnknown("2026-11-30", today = LocalDate.of(2026, 11, 30))
        )
    }

    // ── F2: the first unwatched episode is the only candidate ────────────

    @Test
    fun `the current-season scan stops at an unaired first-unwatched`() {
        val vm = squash(viewModel)

        val scan = vm.substringAfter("val firstUnwatchedInSeason =")
            .substringBefore("if (firstUnwatchedInSeason != null") // the candidate, not the stop

        assertTrue(
            "the candidate is the first UNWATCHED episode - the aired filter " +
                "must not be inside the firstOrNull, because that is what skipped " +
                "E10-E12 and picked E13",
            scan.contains("episode.episodeNumber >= startingEpisode") &&
                scan.contains("episode.episodeNumber !in watchedEpisodesForCurrentSeason") &&
                !scan.contains("isAiredOrUnknown(") &&
                !scan.contains("isKnownAired(")
        )

        val stop = "if (firstUnwatchedInSeason != null" +
            vm.substringAfter("if (firstUnwatchedInSeason != null")
                .substringBefore("val nextUnwatchedInSeason = firstUnwatchedInSeason")

        assertTrue(
            "an unaired first-unwatched ends the walk with no target " +
                "(Animal Control: first unwatched is E10, three weeks out)",
            stop.contains(
                "if (firstUnwatchedInSeason != null && !isKnownAired(firstUnwatchedInSeason.airDate))"
            ) && stop.contains("return null")
        )
    }

    @Test
    fun `the future-season scan keeps the same first-unwatched shape`() {
        val vm = squash(viewModel)
        val candidate = vm.substringAfter("val firstUnwatched = seasonEpisodes.firstOrNull {")
            .substringBefore("if (firstUnwatched != null")

        assertTrue(
            "the candidate is the first unwatched episode, with no aired filter",
            candidate.contains("episode.episodeNumber !in watchedEpisodesForSeason") &&
                !candidate.contains("isAiredOrUnknown(") &&
                !candidate.contains("isKnownAired(")
        )

        val block = "if (firstUnwatched != null" +
            vm.substringAfter("if (firstUnwatched != null")
                .substringBefore("val firstUnwatchedAired = firstUnwatched")
        assertTrue(
            "and an unaired first-unwatched ends the search rather than " +
                "skipping to a later aired season episode",
            block.contains(
                "if (firstUnwatched != null && !isKnownAired(firstUnwatched.airDate))"
            ) && block.contains("return null")
        )
    }

    @Test
    fun `the ghost fallback stops at the first episode after the row`() {
        val vm = squash(viewModel)
        val walk = vm.substringAfter("private suspend fun resolveEpisodeAfterCompletedRow(")
            .substringBefore("private suspend fun kidsFilterUpNext(")

        assertTrue(
            "the candidate is the first episode after the row, not the first " +
                "aired one",
            walk.contains("episode.episodeNumber > floorEpisode") &&
                !walk.contains("isAiredOrUnknown(")
        )
        assertTrue(
            "and if that episode has not aired on a known past date, the walk " +
                "reports the position as unconfirmed - never a later one",
            walk.contains(
                "if (firstUnwatched != null && !isKnownAired(firstUnwatched.airDate))"
            ) && walk.contains("AfterRowWalk.Unconfirmed(")
        )
        assertTrue(
            "and the walk never answers null: a listing that cannot confirm " +
                "the next episode is not a show with nothing left (field " +
                "2026-12-07, marked shows missing from Continue Watching)",
            !walk.contains("return null")
        )
    }

    // ── F1: the Simkl hint is not a way around the gate ──────────────────

    @Test
    fun `a hint the strict gate rejects is not a target and cannot fall through`() {
        val vm = squash(viewModel)

        val hint = vm.substringAfter("val hintEpisodeNotAired =")
            .substringBefore("if (hintEpisodeNotAired)")

        assertTrue(
            "the hint is judged by the same strict rule, on the walked listing's " +
                "own record for that episode",
            hint.contains("seasonEpisodesBySeason[season]") &&
                hint.contains("it.episodeNumber == episode") &&
                hint.contains("!isKnownAired(it.airDate)")
        )
        assertTrue(
            "a rejected hint answers null - the resolver must not hand the " +
                "known pair (which IS the hint) back as next up",
            vm.contains(
                "if (hintEpisodeNotAired) { return null }"
            )
        )

        val guardAt = vm.indexOf("if (hintEpisodeNotAired)")
        // The final fall-through is the second `season = knownSeason,` in the
        // file; the first is the incomplete-watched-state early return, which
        // is the deliberate "cannot judge" path and stays as it was.
        val fallThroughAt = vm.lastIndexOf("season = knownSeason,")
        assertTrue(
            "the guard runs before the known-pair fall-through",
            guardAt in 0 until fallThroughAt
        )
    }

    // ── F3: Gate 2 totals count aired-only episodes ──────────────────────

    @Test
    fun `the totals loop counts only known-aired episodes`() {
        val vm = squash(viewModel)
        val loop = vm.substringAfter("for (season in seasonsToCount.keys.sorted())")
            .substringBefore("val fallbackEpisodeRuntimeMinutes")

        assertTrue(
            "the counting gate is the strict one",
            loop.contains("if (!isKnownAired(episode.airDate)) { continue }")
        )
        assertFalse(
            "and the fail-open rule must not remain in the totals loop",
            loop.contains("isAiredOrUnknown(")
        )
        assertTrue(
            "undated episodes are excluded from the total before it is counted",
            loop.indexOf("isKnownAired(episode.airDate)") <
                loop.indexOf("totalAiredEpisodes++")
        )
        assertTrue(
            "Gate 2 still reads watched >= total, so watched can now cover an " +
                "aired-only total and the show reads as caught up",
            source(HOME_UP_NEXT).contains("return total > 0 && watched >= total")
        )

        // The "N left" label beside those totals follows the same rule; leaving
        // it fail-open would print "4 left" for a show Gate 2 just called
        // caught up. The rule lives in EpisodeRemainingRules and is pinned
        // behaviourally below; here we only check the walk delegates to it and
        // has not kept a fail-open loop of its own.
        val remaining = vm.substringAfter("private suspend fun calculateEpisodesRemaining(")
            .substringBefore("return remaining")
        assertTrue(
            "the remaining count goes through the aired-only rule",
            remaining.contains("remainingAiredEpisodesInSeason(")
        )
        assertFalse(
            "and the old fail-open filter is gone from the walk",
            remaining.contains("isAiredOrUnknown(")
        )
    }

    // ── F3: "N left" behaviour ─────────────────────────────────────────

    @Test
    fun `a mid-season break is not a backlog`() {
        // Animal Control S5 on 2026-11-30, the proving case: E1-E9 aired and
        // watched, E10 airs Dec 13, E11/E12 on Dec 20, E13 has no date.
        // The viewer is as up to date as the schedule allows, so nothing is
        // left - not four episodes.
        val seasonFive =
            (1..9).map { record(it, "2026-09-27") } +
                listOf(
                    record(10, "2026-12-13"),
                    record(11, "2026-12-20"),
                    record(12, "2026-12-20"),
                    record(13, null)
                )

        assertEquals(
            "future episodes and an undated one are not a backlog",
            0,
            remainingAiredEpisodesInSeason(
                season = 5,
                startingSeason = 5,
                startingEpisode = 10,
                episodes = seasonFive,
                watchedEpisodes = (1..9).toSet(),
                today = LocalDate.of(2026, 11, 30)
            )
        )
    }

    @Test
    fun `an aired episode the viewer has not watched still counts across the break`() {
        val seasonFive =
            (1..9).map { record(it, "2026-09-27") } +
                listOf(
                    record(10, "2026-12-13"),
                    record(13, null)
                )

        assertEquals(
            "E9 aired and is unwatched, so exactly one episode is left - the " +
                "withholding is about unaired episodes, not about pretending a " +
                "backlog is finished",
            1,
            remainingAiredEpisodesInSeason(
                season = 5,
                startingSeason = 5,
                startingEpisode = 9,
                episodes = seasonFive,
                watchedEpisodes = (1..8).toSet(),
                today = LocalDate.of(2026, 11, 30)
            )
        )
    }

    @Test
    fun `once the break ends the aired episode becomes the count`() {
        val seasonFive =
            (1..9).map { record(it, "2026-09-27") } +
                listOf(
                    record(10, "2026-12-13"),
                    record(11, "2026-12-20"),
                    record(12, "2026-12-20"),
                    record(13, null)
                )

        assertEquals(
            "on Dec 14 only E10 has aired; E11, E12 and the undated E13 are not " +
                "left to watch yet",
            1,
            remainingAiredEpisodesInSeason(
                season = 5,
                startingSeason = 5,
                startingEpisode = 10,
                episodes = seasonFive,
                watchedEpisodes = (1..9).toSet(),
                today = LocalDate.of(2026, 12, 14)
            )
        )
    }

    @Test
    fun `an undated episode is never left to watch`() {
        assertEquals(
            "a season with no dates at all has nothing provably left",
            0,
            remainingAiredEpisodesInSeason(
                season = 1,
                startingSeason = 1,
                startingEpisode = 1,
                episodes = listOf(record(1, null), record(2, ""), record(3, "garbage")),
                watchedEpisodes = emptySet()
            )
        )

        assertEquals(
            "and an undated episode after an aired one does not add to the count",
            1,
            remainingAiredEpisodesInSeason(
                season = 1,
                startingSeason = 1,
                startingEpisode = 1,
                episodes = listOf(record(1, "2026-11-01"), record(2, null)),
                watchedEpisodes = emptySet(),
                today = LocalDate.of(2026, 11, 30)
            )
        )
    }

    @Test
    fun `the start floor applies to the starting season only`() {
        val episodes = (1..3).map { record(it, "2026-11-01") }

        assertEquals(
            "episodes before the viewer's position in the same season are behind them",
            1,
            remainingAiredEpisodesInSeason(
                season = 5,
                startingSeason = 5,
                startingEpisode = 3,
                episodes = episodes,
                watchedEpisodes = emptySet(),
                today = LocalDate.of(2026, 11, 30)
            )
        )

        assertEquals(
            "a later season has no floor - every aired episode of it is ahead",
            3,
            remainingAiredEpisodesInSeason(
                season = 6,
                startingSeason = 5,
                startingEpisode = 3,
                episodes = episodes,
                watchedEpisodes = emptySet(),
                today = LocalDate.of(2026, 11, 30)
            )
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────

    private fun record(episodeNumber: Int, airDate: String?) =
        EpisodeAirRecord(episodeNumber = episodeNumber, airDate = airDate)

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private companion object {
        const val ROOT = "com/kennyb1201/kbstream/ui/home/"
        const val HOME_VIEW_MODEL = "${ROOT}HomeViewModel.kt"
        const val HOME_UP_NEXT = "${ROOT}HomeUpNext.kt"
        const val AIR_DATE_RULES = "${ROOT}AirDateRules.kt"
    }
}
