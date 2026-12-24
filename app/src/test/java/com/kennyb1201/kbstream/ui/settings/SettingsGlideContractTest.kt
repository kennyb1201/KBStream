package com.kennyb1201.kbstream.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hold to glide on the Settings panes (2026-12-05, the all-screens pass).
 *
 * Settings is the one surface whose rows cannot be NAMED the way a rail's cards
 * can. A pane is a `Column` of rows built by a dozen helpers (`ToggleRow`,
 * `NavigationRow`, a slider, a pill, an ad-hoc card) with conditional rows coming
 * and going as the pane recomposes, and eight panes are lazy lists instead. There
 * is no index that means "the third row" the way a rail's item index means "the
 * third card", so the glide's landing had to be solved differently:
 *
 *  - `KBCard` - the primitive every settings row is built on - files its own node
 *    and its top edge in `GlideRowRegistry` while a pane publishes one, and the
 *    landing is the row nearest the top of the viewport;
 *  - the column panes glide the host's `ScrollState` (the new overload), and the
 *    lazy panes glide their own `LazyListState`;
 *  - DOWN only. UP is how a viewer leaves a pane for the rail above it, and a
 *    pane that also took the hold for UP would keep them in it.
 *
 * Pinned in source shape: the build is the compile check and a `frame:
 * settings-glide` session in the field paste is the acceptance one.
 */
class SettingsGlideContractTest {

    @Test
    fun `a plain scroll container can glide`() {
        val glide = source(GLIDE).normalized()
        assertTrue(
            "the ScrollState overload exists, so the column panes' one gesture is " +
                "the same gesture as a rail's",
            glide.contains("scrollState: ScrollState,") &&
                glide.contains("scrollBy = { pixels -> scrollState.scrollBy(pixels) }")
        )
        assertTrue(
            "and it shares the timing, the watchdog and the counters with every " +
                "other surface rather than re-implementing them",
            glide.contains("private fun holdToGlide(") &&
                glide.contains("scrollState: ScrollState,")
        )
        assertTrue(
            "Settings is one of the surfaces the probe reports, so a paste can " +
                "say whether its hook ever fired",
            glide.contains("\"settings\"")
        )
    }

    @Test
    fun `the column panes glide the host's scroll, down only`() {
        val settings = source(SETTINGS).normalized()
        assertTrue(
            "the host's scroll is the gesture",
            settings.contains("scrollState = scroll,") &&
                settings.contains("surface = \"settings\"") &&
                settings.contains("enabled = glideEnabled,")
        )
        assertTrue(
            "vertical, and only where the pane actually scrolls - the lazy panes " +
                "get their own list's state",
            settings.contains(
                "if (scrollable) { rememberHoldToGlide( scrollState = scroll, " +
                    "axis = GlideAxis.Vertical,"
            )
        )
        assertEquals(
            "DOWN is the only glide key: Up leaves the pane for the rail, and a " +
                "vertical hook takes no other direction",
            0,
            settings.windowCount("axis = GlideAxis.Horizontal,")
        )
    }

    @Test
    fun `the lazy panes glide their own list`() {
        val settings = source(SETTINGS).normalized()
        assertEquals(
            "one helper for the lazy panes, and eight panes using it " +
                "(Integrations, Hidden Titles, Rated Titles, Data, Playback, " +
                "Interface, Video & Audio, Subtitles)",
            9,
            settings.windowCount("rememberSettingsListGlide(")
        )
        assertEquals(
            "Integrations' list state is the one the hook scrolls",
            2,
            settings.windowCount("state = integrationsListState,")
        )
        assertEquals(
            "and each of the other panes passes its own state both to the " +
                "list and to the hook",
            14,
            settings.windowCount("state = listState,")
        )
    }

    @Test
    fun `a landing is a row, not a scroll offset`() {
        val settings = source(SETTINGS).normalized()
        assertTrue(
            "the panes publish the registry the rows file themselves in",
            settings.contains("LocalGlideRowRegistry provides glideRows")
        )
        assertTrue(
            "the column pane lands on the row nearest the top of its own viewport",
            settings.contains("handFocusBack(glideRows.requesterAtTop())") &&
                settings.contains("glideRows.viewportTopPx = bounds.top")
        )
        assertTrue(
            "and a lazy pane lands on the row nearest the top of ITS list",
            settings.contains("handFocusBack(rows.requesterAtTop())") &&
                settings.contains("rows.viewportTopPx = bounds.top")
        )
        assertTrue(
            "the landing is delivered through the verified hand-back - one request " +
                "can miss while the pane is still settling",
            settings.contains("val handFocusBack = rememberFocusHandBack()")
        )
    }

    @Test
    fun `the switch is read on the profile axis, like the row that sets it`() {
        val settings = source(SETTINGS).normalized()
        assertEquals(
            "both reads (the host's and the lazy panes') are seeded on the profile, " +
                "because the store behind the switch is the active profile's - a bare " +
                "remember would leave the pane gliding on the previous profile's " +
                "answer (see SettingsRowKeyRuleContractTest)",
            2,
            settings.windowCount(
                "val profileRowKey = rememberProfileRowKey() val glideEnabled = " +
                    "remember(profileRowKey) { AppPreferences.getHoldToGlide("
            )
        )
        assertEquals(
            "three reads of the switch on this screen: the row that sets it (seeded " +
                "on the profile already) and the pane's two - a fourth is a read that " +
                "has to be shown the same axis",
            3,
            settings.windowCount("AppPreferences.getHoldToGlide(")
        )
    }

    @Test
    fun `every row files itself, so a landing can name it`() {
        val card = source(KB_CARD).normalized()
        assertTrue(
            "the card primitive asks for the registry",
            card.contains("val glideRows = LocalGlideRowRegistry.current")
        )
        assertTrue(
            "files its node against its own top edge in WINDOW pixels, which is " +
                "the frame the pane and the row share",
            card.contains("glideRows.note( glideNode, coordinates.boundsInWindow().top )")
        )
        assertTrue(
            "and owns the node it files, so the landing asks a card rather than " +
                "whatever requester the row's own call site may have attached",
            card.contains(".focusRequester(glideNode)")
        )
        assertTrue(
            "a row that leaves the composition is forgotten, or the landing could " +
                "ask a node that is no longer on screen",
            card.contains(
                "onDispose { if (glideRows != null && glideNode != null) " +
                    "glideRows.forget(glideNode) }"
            )
        )
        val registry = source(REGISTRY).normalized()
        assertTrue(
            "the registry picks the first row at or below the viewport's top, so a " +
                "landing is never a row the top edge has cut in half",
            registry.contains("fun requesterAtTop(): FocusRequester?") &&
                registry.contains(".filter { it.value >= viewportTopPx }")
        )
    }

    @Test
    fun `each glide files its own frame session and closes it`() {
        val settings = source(SETTINGS).normalized()
        assertTrue(
            "the column panes and the lazy panes file under their own labels, so a " +
                "paste can say which of the two glided",
            settings.contains(
                "UiFrameTrace.noteGlideActive(glideActive.value, label = \"settings-glide\")"
            ) && settings.contains(
                "UiFrameTrace.noteGlideActive(active.value, label = \"settings-list-glide\")"
            )
        )
        assertTrue(
            "and every rising edge has its falling edge",
            settings.contains(
                "onDispose { UiFrameTrace.noteGlideActive(false, label = \"settings-glide\") }"
            ) && settings.contains(
                "onDispose { UiFrameTrace.noteGlideActive(false, " +
                    "label = \"settings-list-glide\") }"
            )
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
        const val SETTINGS = "com/kennyb1201/kbstream/ui/settings/SettingsScreen.kt"
        const val GLIDE = "com/kennyb1201/kbstream/ui/home/HoldToGlide.kt"
        const val KB_CARD = "com/kennyb1201/kbstream/ui/components/KBCard.kt"
        const val REGISTRY = "com/kennyb1201/kbstream/ui/components/GlideRowRegistry.kt"
    }
}
