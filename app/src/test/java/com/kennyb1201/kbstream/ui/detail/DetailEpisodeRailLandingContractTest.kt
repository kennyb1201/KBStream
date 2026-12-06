package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the title page's episode rail comes to rest on a single press
 * (2026-12-06).
 *
 * The page's rails were the last horizontal rows in the app landing on a fixed
 * line: a focused episode was pulled to 30% of the row, so every press - and
 * arriving in the rail at all - slid it by a fraction of the row for a one-card
 * step. A hold does not step focus (`rememberDetailRailGlide` scrolls under a
 * stationary highlight), so that pivot was the one motion a tap still made on
 * its own.
 *
 * It is now the same rule as Home's rails and the actor page's filmography
 * (`RailCardLandingSpec`): the episode a press lands on is pinned to the row's
 * start padding, so the highlight stays on the leftmost episode in view and the
 * row follows it by a card per press with the rest of the season ahead. The
 * row's end is the one landing the pin cannot reach, and is left to the list's
 * own clamp. The inset and the row's `contentPadding` are one name, which is
 * what keeps the first and last episodes from being nudged by the difference
 * between them.
 *
 * The rest of the page's rails are left on their own specs on purpose: the page
 * reads drawn cues (glow, scale) in several places, so this pins the one rail
 * that took the shared rule. The arithmetic itself lives in RailLandingTest, and
 * the shared spec is what both call.
 */
class DetailEpisodeRailLandingContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    /** The screen's source with runs of whitespace collapsed, for wiring reads. */
    private fun flat(): String {
        val file = File(sourceRoot, SCREEN)
        assertTrue("source missing: $file", file.isFile)
        return file.readText().replace(Regex("\\s+"), " ")
    }

    @Test
    fun `the episode rail pins the focused card, inset by its own edge padding`() {
        val page = flat()
        // The provider is inside the episodes item and in front of its row, so
        // the spec reaches this LazyRow and nothing else in the page.
        val item = page.substringAfter("key = EPISODES_ROW_KEY")
        val provider = item.indexOf("LocalBringIntoViewSpec provides episodesRailSpec")
        val row = item.indexOf("LazyRow(")
        assertTrue("the episode rail must install a landing of its own", provider >= 0)
        assertTrue("supplied around the row itself", row > provider)
        assertTrue(
            "and it is the shared rule",
            item.contains("RailCardLandingSpec(")
        )
        assertTrue(
            "built from the row's own edge padding, so a card at either end rests " +
                "already landed",
            item.contains("DetailEpisodeRailInset.toPx()")
        )
        assertTrue(
            "the same name is the row's contentPadding, or the landing and the " +
                "content can drift apart and re-nudge the ends",
            item.contains("start = DetailEpisodeRailInset,") &&
                item.contains("end = DetailEpisodeRailInset,")
        )
    }

    @Test
    fun `the 30% pivot is gone and the landing is not installed twice`() {
        val page = flat()
        assertFalse(
            "the fixed-fraction pivot is the motion this replaced",
            page.contains("TvPivotBringIntoViewSpec") || page.contains("parentFraction")
        )
        assertFalse(
            "and no other fixed line may come back in its place",
            page.contains("parentFraction") || page.contains("0.3f * containerSize")
        )
        assertEquals(
            "one provider for the one rail that pivoted - a second install would " +
                "quietly move some other row onto this rule",
            1,
            page.windowCount("LocalBringIntoViewSpec provides episodesRailSpec")
        )
    }

    /** How many times [needle] appears in the page, whitespace-collapsed. */
    private fun String.windowCount(needle: String): Int {
        var count = 0
        var index = indexOf(needle)
        while (index >= 0) {
            count++
            index = indexOf(needle, index + needle.length)
        }
        return count
    }

    private companion object {
        const val SCREEN = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    }
}
