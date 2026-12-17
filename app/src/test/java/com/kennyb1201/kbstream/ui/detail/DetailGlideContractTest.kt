package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hold to glide on the title page (2026-12-05, the all-screens pass).
 *
 * Detail is the one screen whose rails are LANDING-CRITICAL in three different
 * ways at once, so this pin is about the landings rather than about the hook:
 *
 *  - most rails already keep one ordered slot per COLUMN for the page's own
 *    vertical handoff (`chipColumnRequesters`), so their glide reuses those
 *    slots instead of growing a second registry that could fall out of step;
 *  - the episode rail is filed by (season, episode), so its landing resolves
 *    through `episodeFocusRequesters`;
 *  - the season row is filed by season number, so its landing goes through
 *    `seasonFocusRequesters`.
 *
 * HORIZONTAL only. Detail's vertical chain (tab strip, season row, every rail in
 * painted order) is what the page's handoffs were built on; a vertical glide here
 * would have to land on a page item rather than a card, and there is no stable one
 * while the tab's rails come and go. So Down stays the walk it always was.
 *
 * One rail is deliberately NOT wired: the facts strip has no registered card at
 * all (it is a handful of read-only values), so it has nothing to land on, and a
 * hook there would only scroll focus away from the press. The counts below are
 * what keeps that deliberate and not forgotten.
 *
 * Pinned in source shape, like the browse pages': the build is the compile check
 * and a `frame: detail-glide` session in the field paste is the acceptance one.
 */
class DetailGlideContractTest {

    @Test
    fun `every rail that has a landing glides, and the fact strip does not`() {
        val source = source(DETAIL).normalized()
        assertEquals(
            "the page's rails - the shared RailRow plus the episode rail, which " +
                "still supplies its own landing",
            13,
            source.windowCount("RailRow(") + source.windowCount("LazyRow(")
        )
        // Twelve glides: the focusable rails except the facts strip, plus the
        // helper definition. The provider logos LazyRow is display-only and
        // not focusable, so it deliberately has no glide.
        assertEquals(
            "one glide per focusable rail EXCEPT the facts strip, plus the helper " +
                "that installs it - a rail that lost its hook would silently walk " +
                "again, and nothing else in the page would notice",
            12,
            source.windowCount("rememberDetailRailGlide(")
        )
        assertEquals(
            "and every one of them is IN a rail's modifier chain, not declared " +
                "and left unattached",
            11,
            source.windowCount(".then( rememberDetailRailGlide(")
        )
    }

    @Test
    fun `the page glides horizontally and leaves Down to the chain`() {
        val source = source(DETAIL).normalized()
        assertTrue(
            "the helper installs the hook once, on the horizontal axis",
            source.contains("axis = GlideAxis.Horizontal,") &&
                source.contains("surface = \"detail\"")
        )
        assertEquals(
            "no vertical hook: Down is the page's chain (the tab strip, the " +
                "season row and the rails in painted order), and a glide over it " +
                "would land on a page item that the tab's rows keep changing",
            0,
            source.windowCount("axis = GlideAxis.Vertical,")
        )
    }

    @Test
    fun `the switch is Home's, read once per entry, outside the page's own body`() {
        val source = source(DETAIL).normalized()
        assertTrue(
            "the same Settings switch, read once from the context the composition " +
                "already has",
            source.contains(
                "val enabled = remember { AppPreferences.getHoldToGlide(context) }"
            )
        )
        assertTrue(
            "and every rail reads it off the one holder the page builds",
            source.contains("val detailGlide = rememberDetailGlide()") &&
                source.contains("enabled = detailGlide.enabled,") &&
                source.contains("onGlideActiveChange = detailGlide.onActiveChange")
        )
        assertTrue(
            "the holder exists because DetailScreen's own method is at the JVM's " +
                "64 KB limit - the 12:44 run failed with `Method too large` when " +
                "this state block was inline in the body, so it has to stay in a " +
                "method of its own",
            source.contains("private fun rememberDetailGlide(): DetailGlide")
        )
    }

    @Test
    fun `each glide files its own frame session and closes it`() {
        val source = source(DETAIL).normalized()
        assertTrue(
            "a glide filed under another screen's label would be read as that " +
                "screen's frames",
            source.contains(
                "UiFrameTrace.noteGlideActive(active.value, label = \"detail-glide\")"
            )
        )
        assertTrue(
            "and the falling edge closes the label the rising edge opened",
            source.contains(
                "onDispose { UiFrameTrace.noteGlideActive(false, label = \"detail-glide\") }"
            )
        )
    }

    @Test
    fun `a rail lands on the card it stopped at, through the slots it already keeps`() {
        val source = source(DETAIL).normalized()
        assertTrue(
            "the landing is the first fully visible card",
            source.contains("glideLandingIndex(info)?.let(requesterAt)")
        )
        assertTrue(
            "the people rail's slots are its poster COLUMNS (a separator is an " +
                "item with no card), so its landing translates the item the row " +
                "stopped on before it asks for it - landing by item index would " +
                "name the wrong actor on any rail with a separator above the " +
                "landing",
            source.contains(
                "peopleColumns.getOrNull(index) ?.let { column -> " +
                    "chipColumnRequesters[ PEOPLE_ROW_KEY ]?.getOrNull(column) }"
            )
        )
        listOf(
            "GENRE_ROW_KEY",
            "KEYWORDS_ROW_KEY",
            "NETWORK_ROW_KEY",
            "PRODUCTION_ROW_KEY",
            "COLLECTION_ROW_KEY",
            "RECS_ROW_KEY",
            "REVIEWS_ROW_KEY",
            "MEDIA_ROW_KEY"
        ).forEach { rowKey ->
            assertTrue(
                "$rowKey: resolves through the column slots the page's vertical " +
                    "handoff already fills, so the glide names a card and not a " +
                    "position",
                source.contains("chipColumnRequesters[$rowKey] ?.getOrNull(index)")
            )
        }
        assertTrue(
            "the episode rail is filed by (season, episode), so its landing " +
                "resolves through that pair",
            source.contains("episodeFocusRequesters[ season to episode.episodeNumber ]")
        )
        assertTrue(
            "the season row is filed by season number",
            source.contains("seasonFocusRequesters[season]")
        )
    }

    @Test
    fun `every landing is delivered through the verified hand-back`() {
        val source = source(DETAIL).normalized()
        assertTrue(
            "a single request can miss while the row is still settling, so the " +
                "landing is the page's verified one (see rememberFocusHandBack)",
            source.contains("val handFocusBack = rememberFocusHandBack()") &&
                source.contains("handFocusBack(glideLandingIndex(info)?.let(requesterAt))")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    /** Collapses runs of whitespace, so a pin does not encode one indent level. */
    private fun String.normalized(): String = replace(Regex("\\s+"), " ")

    /** A count, not `contains`: every rail has to carry its own wiring. */
    private fun String.windowCount(needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private companion object {
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail/DetailScreen.kt"
    }
}
