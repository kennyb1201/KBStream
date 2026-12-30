package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A local advance card never names an episode this device has already completed.
 *
 * Reported (2026-12-07, TV Home rail): after marking a few episodes of a show
 * watched from the episode list, the show's NEXT UP card still offered the
 * episode that was there before the marks - through a restart - while other
 * shows disappeared. The card is a local `nextup:` card, so it is rebuilt by
 * `HomeViewModel.buildLocalNextUpItem` on every pass, and a restart rebuilds it
 * from scratch: the walk itself was answering with an episode BEHIND the
 * viewer.
 *
 * The ghost rule ([shouldOmitLocalAdvanceCard]) compares the target with the ONE
 * candidate row it was built from, and the candidate row is the show's NEWEST
 * completion. Marking several episodes therefore leaves the row (say E5) later
 * than a stale target (say E3), the two differ, and the ghost rule stays out of
 * the way. [advanceTargetAlreadyCompleted] is the missing comparison: the
 * target against the show's furthest completed episode, which is this device's
 * own row and needs no watched-state walk to be believed.
 */
class AdvancePastCompletedTest {

    @Test
    fun `a target behind the furthest completion is stale`() {
        assertTrue(
            "E3 offered with E5 completed is the reported card",
            advanceTargetAlreadyCompleted(
                targetSeason = 1,
                targetEpisode = 3,
                furthestCompleted = 1 to 5
            )
        )
        assertTrue(
            "the completed episode itself is never a next-up",
            advanceTargetAlreadyCompleted(1, 5, 1 to 5)
        )
        assertTrue(
            "a season boundary is season-major, like every other rule here",
            advanceTargetAlreadyCompleted(1, 12, 2 to 1)
        )
    }

    @Test
    fun `a target past the furthest completion still cards`() {
        assertFalse(advanceTargetAlreadyCompleted(1, 6, 1 to 5))
        assertFalse(advanceTargetAlreadyCompleted(2, 1, 1 to 12))
    }

    @Test
    fun `no evidence abstains`() {
        assertFalse(
            "no completed pair proves nothing; the card keeps today's behavior",
            advanceTargetAlreadyCompleted(1, 3, null)
        )
        assertFalse(
            "a target that prints no pair cannot be compared",
            advanceTargetAlreadyCompleted(null, null, 1 to 5)
        )
        assertFalse(advanceTargetAlreadyCompleted(1, null, 1 to 5))
    }

    @Test
    fun `the fallback floor is the later of the row and the whole show`() {
        assertEquals(1 to 5, advanceFloorPair(1, 3, 1 to 5))
        assertEquals(1 to 3, advanceFloorPair(1, 3, 1 to 2))
        assertEquals(2 to 1, advanceFloorPair(1, 12, 2 to 1))
        assertEquals(1 to 3, advanceFloorPair(1, 3, null))
        assertEquals(1 to 5, advanceFloorPair(null, null, 1 to 5))
        assertNull(
            "neither half names an episode, so there is no floor to walk from",
            advanceFloorPair(null, null, null)
        )
    }

    @Test
    fun `the builder consults the completed floor before printing`() {
        val viewModel = normalized(stripComments(viewModelSource()))
        val builder = viewModel
            .substringAfter("private suspend fun buildLocalNextUpItem(")
            .substringBefore("private suspend fun kidsFilterUpNext(")

        assertTrue(
            "the stale-target verdict must be computed in the builder: $builder",
            builder.contains("advanceTargetAlreadyCompleted(")
        )
        assertTrue(
            "and it must join the ghost rule's omission - never a second print: $builder",
            builder.contains(") || targetBehindCompleted")
        )
        assertTrue(
            "A4: an omitted target is recorded and dropped, never rerouted: $builder",
            builder.contains("recordCwCardVeto(") &&
                builder.contains("reason = if (evidenceIncomplete) \"evidence-incomplete\" else \"omitted\"")
        )
        assertFalse(
            "A4: the fallback reroute is gone from the builder: $builder",
            builder.contains("fallbackEpisodeFloor(")
        )
    }

    @Test
    fun `the walk hands the builder the show's furthest completion`() {
        val viewModel = normalized(stripComments(viewModelSource()))
        val walk = viewModel
            .substringAfter("private suspend fun loadLocalNextUpItems(")
            .substringBefore("private data class LocalNextUpWalk(")

        assertTrue(
            "the floor is built from the completed rows the walk already read: $walk",
            walk.contains("furthestCompletedByShow")
        )
        assertTrue(
            "and it travels into every candidate's build: $walk",
            walk.contains("furthestCompleted = furthestCompletedByShow[")
        )
    }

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
