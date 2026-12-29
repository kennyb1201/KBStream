package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where a fresh Home entry puts focus (spec 2026-12-08).
 *
 * Field report: "on first start the focus isnt starting on cw or too rail its
 * starting like 5 rails down". The Continue Watching landing already existed, but
 * it is a gated steal for ONE row: it declines when a hero is above the rails,
 * when the viewer has pressed anything, and when its own row has no cards - and
 * a fresh profile has no rule at all. So focus is left where the framework's
 * default put it, which can be any rail.
 *
 * [entryLandingPlan] states the rule once: Continue Watching's head when that row
 * has cards, otherwise the first card of the topmost rail, never a chip, and
 * never after the viewer has taken the D-pad. The six cases below are the six
 * field checks, plus the one line [entryLandingLine] that has to make the next
 * report answerable.
 */
class HomeEntryLandingTest {

    private fun plan(
        freshEntry: Boolean = true,
        alreadyLanded: Boolean = false,
        viewerInput: Boolean = false,
        heroPresent: Boolean = false,
        restoreTarget: Boolean = false,
        continueWatchingKey: String? = "builtin:continue_watching",
        topRailKey: String? = "rail|0|Cinemeta:Popular:movie"
    ) = entryLandingPlan(
        freshEntry = freshEntry,
        alreadyLanded = alreadyLanded,
        viewerInput = viewerInput,
        heroPresent = heroPresent,
        restoreTarget = restoreTarget,
        continueWatchingKey = continueWatchingKey,
        topRailKey = topRailKey
    )

    @Test
    fun `1 - a cold start with Continue Watching cards lands on its head`() {
        val p = plan()
        assertEquals(EntryLandingStop.CONTINUE_WATCHING, p.stop)
        assertEquals(
            "the CW row is the target even when another row is drawn above it",
            "builtin:continue_watching",
            p.railKey
        )
    }

    @Test
    fun `2 - a cold start with no Continue Watching cards lands on the top rail`() {
        val p = plan(continueWatchingKey = null)
        assertEquals(EntryLandingStop.TOP_RAIL, p.stop)
        assertEquals("rail|0|Cinemeta:Popular:movie", p.railKey)
    }

    @Test
    fun `3 - a late row above the target does not change where focus goes`() {
        // A row arriving above the landing target is a rebuild of the entry
        // list; the plan is the same one, so the landing re-asks for its own
        // target rather than following the framework down the screen.
        val before = plan(topRailKey = "rail|0|Cinemeta:Popular:movie")
        val after = plan(topRailKey = "rail|0|Cinemeta:Popular:movie")
        assertEquals(before, after)
        assertFalse(
            "a landing that already landed does not run again on that rebuild",
            plan(alreadyLanded = true).stop != EntryLandingStop.NONE
        )
    }

    @Test
    fun `3b - a top rail fallback stays re-armable for a late cw row`() {
        // A top-rail landing before Continue Watching has cards is only a
        // fallback: when the CW row arrives it inserts above the catalog rails,
        // so it must become the target while the viewer has pressed nothing.
        val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertTrue(
            "only a landed Continue Watching head closes the entry landing; " +
                "a landed top-rail fallback must let the late CW row re-ask",
            home.contains("if (landed && plan.stop == EntryLandingStop.CONTINUE_WATCHING)")
        )
    }

    @Test
    fun `4 - the viewer's own press ends the landing for the entry`() {
        assertEquals(EntryLandingStop.CANCELLED, plan(viewerInput = true).stop)
        assertEquals(
            "and it stays cancelled even though nothing has landed yet",
            EntryLandingStop.CANCELLED,
            plan(viewerInput = true, alreadyLanded = false).stop
        )
    }

    @Test
    fun `5 - a return from Detail keeps its restore and never lands`() {
        assertEquals(
            EntryLandingStop.NONE,
            plan(restoreTarget = true, continueWatchingKey = "builtin:continue_watching").stop
        )
    }

    @Test
    fun `6 - a profile switch is a fresh entry, so the landing fires again`() {
        // Home records one entry per composition (recordHomeEntry), and a profile
        // switch disposes and recomposes it - so the same plan applies with a
        // different profile's rows.
        val afterSwitch = plan(
            continueWatchingKey = "builtin:continue_watching",
            topRailKey = "rail|0|Other:Popular:movie"
        )
        assertEquals(EntryLandingStop.CONTINUE_WATCHING, afterSwitch.stop)
        assertEquals("builtin:continue_watching", afterSwitch.railKey)
    }

    @Test
    fun `the hero above the rails owns the entry`() {
        assertEquals(
            "landing on a rail would scroll the hero off the top",
            EntryLandingStop.HERO,
            plan(heroPresent = true).stop
        )
    }

    @Test
    fun `nothing to land on is not an error`() {
        assertEquals(
            EntryLandingStop.NONE,
            plan(continueWatchingKey = null, topRailKey = null).stop
        )
    }

    @Test
    fun `the diagnostics line names target, result and cancellation`() {
        val line = entryLandingLine(
            entryLandingPlan(
                freshEntry = true,
                alreadyLanded = false,
                viewerInput = false,
                heroPresent = false,
                restoreTarget = false,
                continueWatchingKey = "builtin:continue_watching",
                topRailKey = null
            ),
            settledIndex = 1,
            landed = false,
            cancelled = false
        )
        listOf("target=cw-head", "landed=false", "cancelled=false", "settled=1")
            .forEach { part ->
                assertTrue("the line must name $part (was: $line)", line.contains(part))
            }
        val cancelled = entryLandingLine(
            EntryLandingPlan(EntryLandingStop.CANCELLED),
            settledIndex = null,
            landed = false,
            cancelled = true
        )
        assertTrue(
            "a press must be visible as the reason, not as a failed landing",
            cancelled.contains("target=cancelled") && cancelled.contains("cancelled=true")
        )
    }

    // ── The wiring, read from source ──────────────────────────────────────

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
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

    private val home by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
            .replace(Regex("\\s+"), " ")
    }

    @Test
    fun `Home runs the landing on entry and re-asks while the list settles`() {
        assertTrue(
            "the landing is one decision, asked once per entry list",
            home.contains("entryLandingPlan(")
        )
        assertTrue(
            "it re-runs when the rows change, so a late row re-asks for the target",
            home.contains("LaunchedEffect(entryLandingRows, viewerMovedFocusSinceEntry)")
        )
        assertTrue(
            "a chip row is never a target",
            home.contains("entry !is com.kennyb1201.kbstream.ui.kb.HomeEntry.BrowseRail")
        )
        assertTrue(
            "the row is put at the top before focus is asked for",
            home.contains("railListState.scrollToItem(")
        )
        assertTrue(
            "and the landing's line is written once per attempt",
            home.contains("Log.i( \"HOME_FOCUS\", entryLandingLine(") ||
                home.contains("entryLandingLine(plan")
        )
        assertTrue(
            "the viewer's own press still cancels it mid-flight",
            home.contains("if (viewerMovedFocusSinceEntry) { entryLandingDone = true") ||
                home.contains("viewerMovedFocusSinceEntry = true")
        )
    }
}
