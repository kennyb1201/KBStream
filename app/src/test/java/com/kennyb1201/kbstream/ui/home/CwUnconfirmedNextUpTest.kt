package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A listing that cannot CONFIRM the next episode keeps the show's card.
 *
 * Field report 2026-12-07: "all those shows are still missing from cw that i
 * marked watched" - only some episodes marked, episodes still unwatched after
 * them, and the shows on neither Continue Watching nor Upcoming. The listing
 * walk behind the cold-entry ghost fix answered `null` for three different
 * facts, and the builder read every one of them as "omit this show": nothing
 * followed the row, a season could not be read, or the next episode has no known
 * past air date. Only the first is a fact about the show.
 *
 * The walk now answers [HomeViewModel]'s own `AfterRowWalk`: an aired target, an
 * UNCONFIRMED next position, or "nothing left". The builder may drop the card on
 * the last one only; the unconfirmed pair still sits strictly after everything
 * the device has completed, so printing it cannot bring back the finished
 * episode the ghost fix removed.
 */
class CwUnconfirmedNextUpTest {

    @Test
    fun `the walk answers three facts apart and never answers null`() {
        val walk = walk()

        assertTrue(
            "an aired next episode is a real target: $walk",
            walk.contains("return AfterRowWalk.Aired(")
        )
        assertTrue(
            "an episode the listing names but cannot date is reported, not " +
                "dropped: $walk",
            walk.contains("return AfterRowWalk.Unconfirmed(") &&
                walk.contains("!isKnownAired(firstUnwatched.airDate)")
        )
        assertTrue(
            "only a listing that answered may say nothing is left: $walk",
            walk.contains("AfterRowWalk.NothingLeft")
        )
        assertFalse(
            "and no fact about a failed read may be spelled as the end of the " +
                "show: $walk",
            walk.contains("return null")
        )
    }

    @Test
    fun `only a definitive miss ends the show`() {
        val walk = walk()

        assertTrue(
            "a failed season read reports the next position the rows prove: " +
                "$walk",
            walk.contains(
                "return AfterRowWalk.Unconfirmed( season = season, episode = " +
                    "floorEpisode + 1 )"
            )
        )
        assertTrue(
            "an empty season answer is not the end of the show either - a " +
                "parked read answers empty: $walk",
            walk.contains("if (episodes.isEmpty()) {") &&
                !walk.contains("if (episodes.isEmpty()) return null")
        )
        assertTrue(
            "only TMDB's own 404, after a season answered, is the end of the " +
                "show: $walk",
            walk.contains("isDefinitiveMiss(failure) && listingAnswered") &&
                walk.contains("AfterRowWalk.NothingLeft") &&
                walk.contains("var listingAnswered = false")
        )
    }

    @Test
    fun `the builder drops the card only on a proven end of show`() {
        val omission = omission()

        assertTrue(
            "the proven end of the show is the one answer that omits the card: " +
                "$omission",
            omission.contains("AfterRowWalk.NothingLeft -> return null")
        )
        assertTrue(
            "and an unconfirmed next position prints as a plain advance card: " +
                "$omission",
            omission.contains(
                "is AfterRowWalk.Unconfirmed -> ResolvedHomeSeriesTarget( season " +
                    "= walk.season, episode = walk.episode )"
            )
        )
                assertFalse(
            "the walk's answer must not be elvis-dropped - that is the shape " +
                "that lost the viewer's marked shows: $omission",
            omission.contains("rowEpisode = floor.second ) ?: return null")
        )
    }

    private fun walk(): String =
        builder()
            .substringAfter("private suspend fun resolveEpisodeAfterCompletedRow(")
            .substringBefore("private suspend fun kidsFilterUpNext(")

    private fun omission(): String =
        builder()
            .substringAfter("shouldOmitLocalAdvanceCard(")
            .substringBefore("val poster =")

    private fun builder(): String =
        normalized(stripComments(viewModelSource()))
            .substringAfter("private suspend fun buildLocalNextUpItem(")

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
