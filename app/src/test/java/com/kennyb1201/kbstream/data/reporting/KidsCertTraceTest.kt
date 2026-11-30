package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `kids.cert:` diagnostics line (spec 2026-11-30, F3).
 *
 * The kids filter chain logged nothing, so a title that should have been
 * dropped could not be explained from a capture - the last one needed its
 * Detail screen opened by eye. The line has to say three things: which title,
 * what the gate read, and whether that rating was the US entry or a fallback it
 * refused. These pin the wording, including the `missing`/`fallback` pair that
 * marks a title the gate dropped as unknown while Detail still shows a rating.
 */
class KidsCertTraceTest {

    @Test
    fun `a US reading names itself`() {
        assertEquals(
            "kids.cert: id=tmdb:2190 type=series gate=TV-MA source=us",
            kidsCertGateLine("tmdb:2190", "series", gate = "TV-MA", display = "TV-MA")
        )
    }

    @Test
    fun `a missing US entry names the fallback the display keeps`() {
        assertEquals(
            "kids.cert: id=tmdb:2190 type=series gate=- source=missing fallback=TV-Y",
            kidsCertGateLine("tmdb:2190", "series", gate = null, display = "TV-Y")
        )
    }

    @Test
    fun `a miss with nothing to display has no fallback clause`() {
        assertEquals(
            "kids.cert: id=tmdb:1 type=movie gate=- source=missing",
            kidsCertGateLine("tmdb:1", "movie", gate = null, display = null)
        )
    }

    @Test
    fun `a blank reading counts as missing`() {
        assertTrue(
            kidsCertGateLine("tmdb:1", "series", gate = " ", display = "TV-Y")
                .startsWith("kids.cert: id=tmdb:1 type=series gate=- source=missing")
        )
    }

    @Test
    fun `the ring keeps the newest decisions in order and caps itself`() {
        val total = KidsCertTrace.MAX_ENTRIES + 5
        repeat(total) { i -> KidsCertTrace.record("kids.cert: id=fake:$i type=series gate=- source=missing") }
        val lines = KidsCertTrace.lines()
        assertEquals("the ring is capped", KidsCertTrace.MAX_ENTRIES, lines.size)
        assertEquals(
            "the oldest entries are dropped, the newest kept",
            "kids.cert: id=fake:5 type=series gate=- source=missing",
            lines.first()
        )
        assertEquals(
            "and the last decision is last",
            "kids.cert: id=fake:${total - 1} type=series gate=- source=missing",
            lines.last()
        )
    }
}
