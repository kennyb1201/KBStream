package com.kennyb1201.kbstream.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 6898 paste's blind spot (spec 2026-12-11, F1/F3/F4).
 *
 * `home.cwPublish=3784ms`, `home.cwComposed=44041ms`, `home.cwFirstPaint=44042ms`
 * - forty seconds between publishing the cards and composing the rail, and
 * nothing in the report said where the rail was in that window, whether the
 * viewer was even looking at Home, or which tracker feed caused the +72s and
 * +82s publishes. These are the lines that answer those questions.
 */
class CwComposeTraceTest {

    private fun facts(
        entry: Int = 2,
        total: Int = 31,
        firstVisible: Int = 0,
        offset: Int = 0,
        visible: Boolean = true,
        foreground: Boolean = true,
        sinceHomeEntryMs: Long = 44_000L
    ) = CwComposeFacts(
        entry = entry,
        total = total,
        firstVisible = firstVisible,
        firstVisibleOffset = offset,
        visible = visible,
        foreground = foreground,
        sinceHomeEntryMs = sinceHomeEntryMs
    )

    @Test
    fun `a compose line names the entry, the window and the spans`() {
        val line = cwComposeLine(
            event = "compose",
            facts = facts(),
            cards = 48,
            publishToComposeMs = 40_257L
        )
        assertTrue(line, line.contains("event=compose"))
        assertTrue("the entry is 1-based and shows the column's length", line.contains("entry=3/31"))
        assertTrue(line.contains("firstVisible=0"))
        assertTrue(line.contains("visible=true"))
        assertTrue(line.contains("belowFold=false"))
        assertTrue(line.contains("home=foreground"))
        assertTrue(line.contains("sinceHomeEntry=+44000ms"))
        assertTrue(line.contains("cards=48"))
        assertTrue("the gap is printed, not left to subtraction", line.contains("publishToCompose=+40257ms"))
    }

    @Test
    fun `a rail the arrangement put below the window says so instead of looking starved`() {
        val line = cwComposeLine(
            event = "compose",
            facts = facts(entry = 9, total = 31, firstVisible = 0, visible = false),
            cards = 48
        )
        assertTrue(line.contains("visible=false"))
        assertTrue("F2: below the composed window is the viewer's arrangement, not a failure", line.contains("belowFold=true"))
        assertTrue(line.contains("entry=10/31"))
    }

    @Test
    fun `an unknown position prints - instead of a false zero`() {
        val line = cwComposeLine(
            event = "publish",
            facts = CwComposeFacts(),
            cards = 48
        )
        assertTrue(line.contains("entry=-/-"))
        assertTrue(line.contains("firstVisible=-1"))
        assertTrue("an unknown offset is '-', never '+-1ms'", line.contains("sinceHomeEntry=-"))
        assertFalse(line.contains("publishToCompose"))
    }

    @Test
    fun `the paint line carries the compose-to-paint span`() {
        val line = cwComposeLine(
            event = "paint",
            facts = facts(),
            cards = 48,
            publishToComposeMs = 40_257L,
            composeToPaintMs = 1L
        )
        assertTrue(line.contains("composeToPaint=+1ms"))
    }

    @Test
    fun `every position suffix is the same words`() {
        val suffix = cwPositionSuffix(facts(visible = false))
        assertTrue(suffix.contains(" entry=3/31 firstVisible=0"))
        assertTrue(suffix.contains(" offset=0"))
        assertTrue(suffix.contains(" visible=false belowFold=true"))
        assertTrue(suffix.contains(" home=foreground"))
        assertTrue(suffix.contains(" sinceHomeEntry=+44000ms"))
    }

    @Test
    fun `a feed line names the leg, both ends and what it changed`() {
        val line = cwFeedLine(
            feed = "TRAKT",
            launchedAtMs = 16_000L,
            arrivedAtMs = 72_086L,
            cards = 24,
            publishCards = 108,
            change = "+91 -65 ~3"
        )
        assertTrue(line, line.contains("cwFeed: feed=TRAKT"))
        assertTrue(line.contains("launched=+16000ms"))
        assertTrue(line.contains("arrived=+72086ms"))
        assertTrue(line.contains("cards=24"))
        assertTrue(line.contains("publish=108"))
        assertTrue(line.contains("changed=+91 -65 ~3"))
    }

    @Test
    fun `a feed that does not answer still leaves a line`() {
        val line =
            cwFeedFailedLine(
                feed = "TRAKT",
                launchedAtMs = 16_000L,
                failedAtMs = 119_500L,
                error = IllegalStateException("trakt.tv did not answer: network")
            )
        assertTrue(line, line.contains("cwFeed: feed=TRAKT"))
        assertTrue(line.contains("launched=+16000ms"))
        assertTrue(line.contains("failed=+119500ms"))
        assertTrue("the slot keeps its cards, and the line says so", line.contains("cards=kept"))
        assertTrue("what it threw, by name", line.contains("reason=IllegalStateException"))
        assertTrue(line.contains("msg=trakt.tv did not answer: network"))
        assertTrue("one line, whatever the message held", !line.contains("\n"))

        val noError = cwFeedFailedLine("SIMKL", 1_000L, 2_000L, null)
        assertTrue(noError, noError.contains("reason=no-answer"))
        assertTrue("and no empty msg=", !noError.contains("msg="))
    }

    @Test
    fun `the season line is a verdict, not a number to interpret`() {
        val over = cwSeasonLine(net = 590, cards = 48, buildMs = 5_600L)
        assertTrue(over, over.contains("net=590"))
        assertTrue(over.contains("budget=150"))
        assertTrue("over budget is a fact in the paste", over.contains("over=true"))

        val under = cwSeasonLine(net = 120, cards = 48, buildMs = 1_000L)
        assertTrue(under.contains("over=false"))
    }

    @Test
    fun `the budgets are the spec's own numbers`() {
        assertEquals(500L, CW_PUBLISH_TO_COMPOSE_BUDGET_MS)
        assertEquals(3_000L, CW_FIRST_PAINT_BUDGET_MS)
        assertEquals(150, CW_SEASON_NET_BUDGET)
        assertTrue("a coalesce window shorter than a tracker round trip", CW_FEED_COALESCE_MS in 1L..500L)
    }
}
