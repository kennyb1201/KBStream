package com.kennyb1201.kbstream.ui.search

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hold to glide on the Search screen (2026-12-05, the all-screens pass).
 *
 * Search is two surfaces in one: the Titles rail and the Browse browser's chipless
 * result rails, which the field calls "browse". Both are poster rails under a
 * mixed page (a field, chips, a chip grid, then rails), so the glide here is
 * HORIZONTAL only - a vertical glide over that page would take over Down while
 * there is nothing stable to land on - and every landing has to be resolved
 * through the key space its own rail registered its tiles with.
 *
 * That last point is the one a "generic" landing gets wrong. The rails register
 * tiles under four different key spaces (`type:id`, `collection:id`,
 * `keyword:id`, the studio key) inside one registry, so an index -> requester
 * lookup that guesses the space lands nowhere - and a glide that lands nowhere
 * leaves focus to the framework's next pass, which on this page is the search
 * field at the very top. Hence one pin per rail: the landing names the SAME
 * constant and the SAME item key the tiles registered with.
 *
 * Also pinned, because they are the two things that make the field paste
 * readable: the switch is read once per entry (Home's), and the frame session is
 * filed under `search-glide` rather than Home's label.
 */
class SearchGlideContractTest {

    private val search by lazy { source(SEARCH).normalized() }
    private val part2 by lazy { source(SEARCH_PART2).normalized() }
    private val glide by lazy { source(HOLD_TO_GLIDE).normalized() }

    @Test
    fun `the Titles rail glides on its own state, on the horizontal axis`() {
        assertTrue(
            "the Titles rail's row carries the hook on the screen's own rail state",
            search.contains("RailRow(") &&
                search.contains("state = titlesRailState,") &&
                search.contains("rememberHoldToGlide(") &&
                search.contains("state = titlesRailState,") &&
                search.contains("axis = GlideAxis.Horizontal,") &&
                search.contains("enabled = holdToGlide,") &&
                search.contains("surface = \"search\",")
        )
        assertTrue(
            "and its landing is the tile the row stopped on, by that tile's own key",
            search.contains("onLanded = { info ->") &&
                search.contains("glideLandingIndex(info)") &&
                search.contains("titlesResultIndex(it)") &&
                search.contains("searchTileFocusKey(") &&
                search.contains("TITLES_RAIL_FOCUS_KEY")
        )
    }

    @Test
    fun `every titled rail shares one switch and one frame session`() {
        assertTrue(
            "the rail component installs the hook itself, so six rails cannot be " +
                "wired five different ways",
            part2.contains(
                "if (glide != null) { rememberHoldToGlide( state = state, axis = " +
                    "GlideAxis.Horizontal, enabled = glide.enabled, surface = \"search\","
            )
        )
        assertTrue(
            "and a rail composed without one keeps walking (the phone's rails do)",
            part2.contains("} else { Modifier }")
        )
        assertTrue(
            "the switch is Home's, read once per entry - a LocalContext read inside " +
                "remember{} is a @Composable call from a non-composable lambda",
            search.contains(
                "val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }"
            )
        )
    }

    @Test
    fun `all five result rails hand a landing over`() {
        assertEquals(
            "the add-on, collections, keywords, people and studios rails",
            5,
            search.windowCount("glide = railGlide,")
        )
        assertEquals(
            "one landing per rail",
            5,
            search.windowCount("onGlideLanded = { index ->")
        )
    }

    @Test
    fun `each landing names the key space its own tiles registered with`() {
        assertTrue(
            "add-on tiles register under railKey + \"type:id\"",
            search.contains(
                "val landed = group.results.getOrNull(index) handFocusBack( landed?.let " +
                    "{ result -> titleTileFocusRequesters[ searchTileFocusKey( railKey, " +
                    "\"\${result.type}:\${result.id}\" ) ] } )"
            )
        )
        assertTrue(
            "collections register under collection:id",
            search.contains(
                "searchTileFocusKey( COLLECTIONS_RAIL_FOCUS_KEY, " +
                    "\"collection:\${collection.id}\" )"
            )
        )
        assertTrue(
            "keywords register under keyword:id",
            search.contains(
                "searchTileFocusKey( KEYWORDS_RAIL_FOCUS_KEY, \"keyword:\${keyword.id}\" )"
            )
        )
        assertTrue(
            "people register under actor:id",
            search.contains(
                "searchTileFocusKey( ACTORS_RAIL_FOCUS_KEY, \"actor:\${person.id}\" )"
            )
        )
        assertTrue(
            "studios register under the hit's own composite key",
            search.contains(
                "searchTileFocusKey( STUDIOS_RAIL_FOCUS_KEY, studio.key )"
            )
        )
    }

    @Test
    fun `the frame session is Search's own and is closed on dispose`() {
        assertTrue(
            "a glide filed under home-glide would be read as Home in the paste",
            search.contains(
                "UiFrameTrace.noteGlideActive(glideActive.value, label = \"search-glide\")"
            )
        )
        assertTrue(
            "and the falling edge closes it, so the next screen's frames are not " +
                "filed under this one",
            search.contains(
                "onDispose { UiFrameTrace.noteGlideActive(false, label = \"search-glide\") }"
            )
        )
    }

    @Test
    fun `the probe counts per surface, not in one shared pair of lanes`() {
        assertTrue(
            "a second surface with a hook would otherwise blend its counters into " +
                "Home's, and the paste could not say which screen an st=2 is",
            glide.contains("private val SURFACES = arrayOf(") &&
                glide.contains("home: glideHook[\$surface]") &&
                glide.contains("fun noteComposed(surface: String, enabled: Boolean)")
        )
        assertTrue(
            "and the report asks for every surface's line",
            source(DIAGNOSTICS).normalized().contains("GlideProbe.lines()?.let { lines += it }")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    /** Collapses runs of whitespace, so a pin does not encode one indent level. */
    private fun String.normalized(): String = replace(Regex("\\s+"), " ")

    /** A count, not `contains`: the six rails each have to carry their own wiring. */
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
        const val SEARCH = "com/kennyb1201/kbstream/ui/search/SearchScreen.kt"
        const val SEARCH_PART2 = "com/kennyb1201/kbstream/ui/search/SearchScreenPart2.kt"
        const val HOLD_TO_GLIDE = "com/kennyb1201/kbstream/ui/home/HoldToGlide.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
    }
}
