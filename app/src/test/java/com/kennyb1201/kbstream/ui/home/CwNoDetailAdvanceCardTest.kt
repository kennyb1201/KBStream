package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A show with no resolvable TMDB detail still gets an advance card.
 *
 * Field report 2026-12-07: "all those shows are still missing from cw that i
 * marked watched" - some episodes marked, episodes still unwatched after them,
 * the shows on neither Continue Watching nor Upcoming. One of the two silent
 * drops behind it was this: `buildLocalNextUpItem` answered `null` the moment
 * the show's detail did not resolve (`detail?.id ?: return null`), and since the
 * mark is what deleted the resume row, the show lost its only card.
 *
 * [nextAdvancePair] is what the card prints then: one past the furthest episode
 * the device's rows prove. It is strictly after every completed row, so it can
 * never be the finished episode the cold-entry ghost fix removed, and the card
 * claims nothing the rows do not say - no stream id, no air date, no counts.
 */
class CwNoDetailAdvanceCardTest {

    @Test
    fun `the unenriched card prints the episode after the row`() {
        assertEquals(
            "the row's own season, one episode on",
            1 to 6,
            nextAdvancePair(rowSeason = 1, rowEpisode = 5, furthestCompleted = null)
        )
    }

    @Test
    fun `a later completion is the floor`() {
        assertEquals(
            "a tracker-known episode ahead of the row wins - the card may not " +
                "print an episode the state knows is watched",
            1 to 10,
            nextAdvancePair(
                rowSeason = 1,
                rowEpisode = 5,
                furthestCompleted = 1 to 9
            )
        )
        assertEquals(
            "and the floor's own season carries the next episode",
            3 to 3,
            nextAdvancePair(
                rowSeason = 2,
                rowEpisode = 9,
                furthestCompleted = 3 to 2
            )
        )
    }

    @Test
    fun `a row with no episode and no completion has no card`() {
        assertNull(
            "a whole-show mark names no episode: there is no number to print, " +
                "and inventing S1E1 is the floor the ghost spec closed",
            nextAdvancePair(rowSeason = null, rowEpisode = null, furthestCompleted = null)
        )
    }

    @Test
    fun `the builder no longer drops a show whose detail did not resolve`() {
        val builder = builder()

        assertTrue(
            "the no-detail path must build a card from the row: $builder",
            builder.contains("val next = nextAdvancePair(") &&
                builder.contains("return localAdvanceItem(")
        )
        assertFalse(
            "and nothing may still turn a missing detail id into a drop: $builder",
            builder.contains("val tmdbId = detail?.id ?: return null")
        )
        assertTrue(
            "the target is the number alone - no stream id, no date, no counts: " +
                "$builder",
            builder.contains(
                "target = ResolvedHomeSeriesTarget( season = next.first, " +
                    "episode = next.second ),"
            )
        )
    }

    @Test
    fun `the one print site takes a detail it may not have`() {
        val card = card()

        assertTrue(
            "the card builder claims nothing it cannot know without a detail: " +
                "$card",
            card.contains("detail: TmdbDetail?,") &&
                card.contains("nextEpisodeAir = detail?.nextEpisodeToAir,") &&
                card.contains("tmdbId: Int?")
        )
    }

    private fun builder(): String =
        normalized(stripComments(viewModelSource()))
            .substringAfter("private suspend fun buildLocalNextUpItem(")
            .substringBefore("private fun localAdvanceItem(")

    private fun card(): String =
        normalized(stripComments(viewModelSource()))
            .substringAfter("private fun localAdvanceItem(")
            .substringBefore("private sealed interface AfterRowWalk {")

    private fun viewModelSource(): String =
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun stripComments(text: String): String =
        text.lineSequence()
            .joinToString("\n") { line ->
                val marker = line.indexOf("//")
                if (marker < 0) line else line.substring(0, marker)
            }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()
}
