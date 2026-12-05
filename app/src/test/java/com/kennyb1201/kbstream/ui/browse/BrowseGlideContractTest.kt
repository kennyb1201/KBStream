package com.kennyb1201.kbstream.ui.browse

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hold to glide on the discover pages (2026-12-05, the all-screens pass).
 *
 * Studio, Decade, Tag and Actor are the same page shape: a `LazyColumn` of poster
 * rails, each rail a `LazyRow` of cards. Home's glide is the same shape, so the
 * wiring is the same two hooks - vertical on the column (Down), horizontal on the
 * row (Left/Right) - except for the LANDINGS, which are this family's own:
 *
 *  - the column lands on the head card of the first rail still on screen, because
 *    a page item is a rail (a title and a row), not a card, and leaving the D-pad
 *    to the framework's next pass lands it on the section heading;
 *  - the row lands on the card the row stopped at, resolved by the key that card
 *    registered under - these pages key cards by type:id / credit id, not by
 *    position.
 *
 * The Collection page is one rail and no column, so it carries the horizontal
 * hook only.
 *
 * Pinned in source shape, like the Library's grid: the build is the compile
 * check and a `frame: <page>-glide` session in the field paste is the acceptance
 * one.
 */
class BrowseGlideContractTest {

    private val pages = listOf(
        "studio" to STUDIO,
        "decade" to DECADE,
        "tag" to TAG,
        "actor" to ACTOR
    )

    @Test
    fun `every rail page glides both of its axes`() {
        pages.forEach { (surface, path) ->
            val source = source(path).normalized()
            assertEquals(
                "$surface: the column hook and the row hook",
                2,
                source.windowCount("rememberHoldToGlide(")
            )
            assertTrue(
                "$surface: Down glides the rails column",
                source.contains("axis = GlideAxis.Vertical,")
            )
            assertTrue(
                "$surface: Left/Right glides one rail",
                source.contains("axis = GlideAxis.Horizontal,")
            )
            assertTrue(
                "$surface: the hook counts in its own probe lanes",
                source.contains("surface = \"$surface\"")
            )
        }
    }

    @Test
    fun `each page files its own frame session and closes it`() {
        pages.forEach { (surface, path) ->
            val source = source(path).normalized()
            assertTrue(
                "$surface: a glide filed under another page's label would be read " +
                    "as that page's",
                source.contains(
                    "UiFrameTrace.noteGlideActive(glideActive.value, " +
                        "label = \"$surface-glide\")"
                )
            )
            assertTrue(
                "$surface: and the falling edge closes the label the rising edge " +
                    "opened",
                source.contains(
                    "onDispose { UiFrameTrace.noteGlideActive(false, " +
                        "label = \"$surface-glide\") }"
                )
            )
        }
    }

    @Test
    fun `the switch is Home's, read once per entry`() {
        pages.forEach { (surface, path) ->
            val source = source(path).normalized()
            assertTrue(
                "$surface: the same Settings switch, taken from the context the " +
                    "composition already has",
                source.contains(
                    "val holdToGlide = remember { AppPreferences.getHoldToGlide(glideContext) }"
                ) && source.contains("enabled = holdToGlide,")
            )
        }
    }

    @Test
    fun `a rail lands on the card it stopped at, by that card's key`() {
        pages.forEach { (surface, path) ->
            val source = source(path).normalized()
            assertTrue(
                "$surface: the row lands on the first fully visible card",
                source.contains("glideLandingIndex(info)")
            )
            assertTrue(
                "$surface: and asks for it through the rail's own registry, so a " +
                    "card that is not the last one focused can still be named",
                source.contains("cardFocusRequesters.getOrPut(")
            )
        }
        assertTrue(
            "the column lands through the per-rail head requesters, not by index " +
                "into its own item list (the branches make that number a guess)",
            pages.all { (_, path) ->
                source(path).normalized().contains("railLandingRequesters.getOrPut(")
            }
        )
    }

    @Test
    fun `the Collection page glides its one rail, and no column`() {
        val source = source(COLLECTION).normalized()
        assertEquals(
            "one hook: the page is a header and a single rail",
            1,
            source.windowCount("rememberHoldToGlide(")
        )
        assertTrue(
            "horizontal only",
            source.contains("axis = GlideAxis.Horizontal,") &&
                !source.contains("axis = GlideAxis.Vertical,")
        )
        assertTrue(
            "filed under its own label",
            source.contains("label = \"collection-glide\"") &&
                source.contains("surface = \"collection\"")
        )
        assertTrue(
            "and landing on the film the row stopped at, by its key",
            source.contains("cardFocusRequesters.getOrPut(cardKey)") &&
                source.contains("glideLandingIndex(info)")
        )
    }

    // ── source access ─────────────────────────────────────────────────────

    /** Collapses runs of whitespace, so a pin does not encode one indent level. */
    private fun String.normalized(): String = replace(Regex("\\s+"), " ")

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
        const val STUDIO = "com/kennyb1201/kbstream/ui/studio/StudioScreen.kt"
        const val DECADE = "com/kennyb1201/kbstream/ui/decade/DecadeScreen.kt"
        const val TAG = "com/kennyb1201/kbstream/ui/tag/TagScreen.kt"
        const val ACTOR = "com/kennyb1201/kbstream/ui/actor/ActorScreen.kt"
        const val COLLECTION = "com/kennyb1201/kbstream/ui/collection/CollectionScreen.kt"
    }
}
